package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.events.ServerBuildList;
import com.direwolf20.buildinggadgets2.common.events.ServerTickHandler;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.util.*;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Server thread only. BG2 sees the entire neighbourhood but only plans one slice at a time. */
public final class LargePaste {
    private static final long BUDGET = 8_000_000L;
    private static final TicketType<UUID> TICKET = TicketType.create("blueprint_gadget:paste", UUID::compareTo);
    private static final Deque<LargePaste> pending = new ArrayDeque<>();
    private static final Map<ServerBuildList, Delivery> active = new IdentityHashMap<>();
    private static LargePaste current;
    private static int cold;

    private final ServerPlayer player;
    private final ServerLevel level;
    private final InteractionHand hand;
    private final ItemStack tool, snapshot, shadow;
    private final int started, energy;
    private final boolean creative, replace, skipAir;
    private final BlockPos origin;
    private final ArrayList<StatePos> source;
    private final ArrayList<StatePos> cells = new ArrayList<>(), special = new ArrayList<>();
    private final Map<BlockPos, BlockState> pairs = new HashMap<>();
    private int skipped;
    private final Set<BlockPos> endpoints = new HashSet<>();
    private final ArrayList<StatePos> extras = new ArrayList<>();
    private final Set<ChunkPos> chunks = new LinkedHashSet<>();
    private final Delivery delivery;
    private final FakeRenderingWorld world;
    private final Map<BlockState,List<ItemStack>> prices = new IdentityHashMap<>();
    private final Map<Object,Integer> available = new HashMap<>();
    private ServerBuildList job;
    private Iterator<ChunkPos> requests;
    private ChunkPos waiting;
    private int index, checked;
    private enum Phase { SCAN, LOAD, FILTER, SHAPES, PLAN, PUBLISH }
    private Phase phase = Phase.SCAN;

    private LargePaste(ServerPlayer p, ItemActionContext ctx, BlockPos origin, ArrayList<StatePos> source) {
        player = p;
        level = p.serverLevel();
        hand = ctx.hand();
        tool = ctx.stack();
        shadow = tool.copy();
        snapshot = normalized(tool);
        energy = BuildingUtils.getEnergyStored(tool);
        started = p.server.getTickCount();
        creative = p.isCreative();
        replace = GadgetNBT.getPasteReplace(tool);
        skipAir = tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getBoolean("blueprint_skip_air");
        this.origin = origin;
        this.source = source;
        delivery = new Delivery(level);
        world = new FakeRenderingWorld(level, new ArrayList<>(), origin);
    }

    private static ItemStack normalized(ItemStack tool) {
        var copy = tool.copy();
        GadgetNBT.clearAnchorPos(copy);
        copy.remove(BG2DataComponents.FORGE_ENERGY);
        return copy;
    }

    public static boolean begin(ItemActionContext ctx, BlockPos origin) {
        var tool = ctx.stack();
        if (!(ctx.player() instanceof ServerPlayer p) || !GadgetMode.BLUEPRINTS.matches(tool)
                || !GadgetNBT.getMode(tool).getId().getPath().equals("paste")) return false;
        if (pending.stream().anyMatch(task -> task.player == p) || PastePayments.running(p, tool, origin)) return true;
        var source = BG2Data.get(p.server.overworld()).getCopyPasteList(GadgetNBT.getUUID(tool), false);
        if (source == null || source.size() < 16384 && (source.size() <= 64 || !MeSupply.automatic(tool))) return false;
        if (source.size() > 100_000 || RailPlan.blocked(source)) {
            p.displayClientMessage(Component.translatable(source.size() > 100_000 ? "bp.pasteLimit" : "bp.railVersion"), false);
            return true;
        }
        var task = new LargePaste(p, ctx, origin, source);
        if (source instanceof RailPlan plan) {
            for (var arc : plan.arcs) for (var end : List.of(arc.a(), arc.b())) {
                var pos = origin.offset(end.pos());
                if (!task.inside(pos)) {
                    p.displayClientMessage(Component.translatable("bp.railBounds"), false);
                    return true;
                }
                task.chunks.add(new ChunkPos(pos));
                task.endpoints.add(end.pos());
            }
        }
        pending.add(task);
        task.progress();
        return true;
    }

    static boolean cancel(ServerPlayer player, ItemStack tool) {
        return pending.removeIf(task -> {
            if (task.player != player || task.tool != tool) return false;
            task.delivery.release();
            return true;
        });
    }

    static void clear() {
        PastePayments.settle(true);
        pending.forEach(task -> task.delivery.release());
        pending.clear();
        active.values().forEach(Delivery::release);
        active.clear();
    }

    private boolean valid() {
        return !player.isRemoved() && !player.isSpectator() && player.level() == level
                && player.isCreative() == creative && player.getItemInHand(hand) == tool
                && AxisLocks.read(tool).reachable(player, tool, origin)
                && ItemStack.matches(normalized(tool), snapshot)
                && BG2Data.get(player.server.overworld()).getCopyPasteList(GadgetNBT.getUUID(tool), false) == source;
    }

    static void tick(ServerTickEvent.Post event) {
        PastePayments.settle(false);
        active.entrySet().removeIf(entry -> {
            var job = entry.getKey();
            var delivery = entry.getValue();
            if (ServerTickHandler.buildMap.get(job.buildUUID) == job || --delivery.grace > 0) return false;
            delivery.release();
            return true;
        });
        long deadline = System.nanoTime() + BUDGET;
        cold = 2;
        for (int n = pending.size(); n > 0; n--) {
            var task = pending.removeFirst();
            boolean retain = false;
            try {
                int age = task.player.server.getTickCount() - task.started;
                if (age >= 1200 || !task.valid()) {
                    if (!task.player.isRemoved()) task.player.displayClientMessage(Component.translatable(
                            age >= 1200 ? "bp.pasteTimeout" : "bp.pasteCancelled"), false);
                } else {
                    while (task.phase != Phase.PUBLISH && task.step() && System.nanoTime() < deadline) {
                        // Check the shared deadline between slices.
                    }
                    if (task.phase == Phase.PUBLISH) task.publish();
                    else {
                        if (age % 5 == 0) task.progress();
                        pending.addLast(task);
                        retain = true;
                    }
                }
            } catch (RuntimeException error) {
                retain = false;
                com.mojang.logging.LogUtils.getLogger().error("Blueprint preparation failed", error);
                task.player.displayClientMessage(Component.translatable("bp.pasteCancelled"), false);
            } finally {
                if (!retain && !active.containsKey(task.job)) task.delivery.release();
            }
            if (System.nanoTime() >= deadline) break;
        }
    }

    private void progress() {
        int percent = switch (phase) {
            case SCAN -> index * 10 / source.size();
            case LOAD -> 10 + checked * 10 / Math.max(1, chunks.size());
            case FILTER -> 20 + index * 20 / source.size();
            case SHAPES -> 40 + index * 10 / Math.max(1, cells.size());
            case PLAN -> 50 + index * 50 / Math.max(1, cells.size());
            case PUBLISH -> 100;
        };
        player.displayClientMessage(Component.translatable("bp.preparing", percent), true);
    }

    private boolean inside(BlockPos pos) {
        return level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos);
    }

    private boolean include(StatePos c) {
        return !c.state.is(Blocks.VOID_AIR) && (!(skipAir || !replace) || !c.state.isAir())
                && (replace || !(c instanceof FillCell f && f.occupied)) && !LootCell.skip(c, player);
    }

    private void next(Phase next) {
        index = 0;
        phase = next;
    }

    private boolean step() {
        switch (phase) {
            case SCAN -> {
                int end = Math.min(index + 512, source.size());
                for (; index < end; index++) {
                    var c = source.get(index);
                    var pos = origin.offset(c.pos);
                    if (!include(c) || !inside(pos)) continue;
                    chunks.add(new ChunkPos(pos));
                    if (PairedBlocks.supported(c.state)) pairs.put(c.pos, PairedBlocks.clean(c.state));
                }
                if (index == source.size()) {
                    requests = chunks.iterator();
                    next(Phase.LOAD);
                }
            }
            case LOAD -> {
                var cache = level.getChunkSource();
                if (requests.hasNext()) {
                    if (cold == 0) return false;
                    var chunk = requests.next();
                    if (cache.getChunkNow(chunk.x, chunk.z) == null) cold--;
                    cache.addRegionTicket(TICKET, chunk, 2, delivery.key);
                    delivery.held.add(chunk);
                    return true;
                }
                if (waiting == null && checked < delivery.held.size()) waiting = delivery.held.get(checked);
                if (waiting != null) {
                    if (cache.getChunkNow(waiting.x, waiting.z) == null) return false;
                    checked++;
                    waiting = null;
                } else {
                    next(Phase.FILTER);
                }
            }
            case FILTER -> {
                int size = source.size();
                int end = Math.min(index + 256, size);
                for (; index < end; index++) {
                    var c = source.get(index);
                    if (!include(c)) continue;
                    if (PairedBlocks.supported(c.state)) {
                        if (!pairs.containsKey(c.pos)) continue;
                        int first = cells.size();
                        if (!PairedBlocks.appendPair(pairs, cells, c, level, player, origin, tool)) skipped++;
                        for (int i = first; i < cells.size(); i++) {
                            var half = cells.get(i);
                            world.setBlock(half.pos, half.state, 0);
                            if (PairedBlocks.primary(half.state)) special.add(half);
                        }
                        continue;
                    }
                    var pos = origin.offset(c.pos);
                    if (!inside(pos) || replace && FillCell.keep(c, level, origin)) continue;
                    var b = c.state.getBlock();
                    if (replace && b == Blocks.AIR && level.getBlockState(pos) == c.state) continue;
                    if (replace && (b instanceof WallBlock || b instanceof FenceBlock || b instanceof IronBarsBlock)
                            && sameFence(c.state, level.getBlockState(pos))) continue;
                    cells.add(c);
                    if (c instanceof LootCell) special.add(c);
                    if (endpoints.contains(c.pos) || c instanceof LootCell loot && loot.frameCounts() != 0)
                        extras.add(c);
                    world.setBlock(c.pos, c.state, 0);
                }
                if (index == size) {
                    if (skipped > 0) player.displayClientMessage(Component.translatable("bp.pairSkipped", skipped), false);
                    next(Phase.SHAPES);
                }
            }
            case SHAPES -> {
                int end = Math.min(index + 128, cells.size());
                for (; index < end; index++) {
                    var c = cells.get(index);
                    try {
                        world.setBlock(c.pos, Block.updateFromNeighbourShapes(c.state, world, c.pos), 0);
                    } catch (Exception ignored) {
                        // Same fallback as BG2: keep the original state.
                    }
                }
                if (index == cells.size()) next(Phase.PLAN);
            }
            case PLAN -> {
                int end = Math.min(index + 64, cells.size());
                if (index < end && (creative || BuildingUtils.hasEnoughEnergy(shadow))) {
                    plan(new ArrayList<>(cells.subList(index, end)));
                    index = end;
                } else next(Phase.PUBLISH);
            }
            default -> throw new IllegalStateException();
        }
        return true;
    }

    private void plan(ArrayList<StatePos> part) {
        current = this;
        try {
            var id = replace ? BuildingUtils.exchange(level, player, part, origin, shadow, true, false)
                    : BuildingUtils.build(level, player, part, origin, shadow, true);
            var piece = ServerTickHandler.buildMap.remove(id);
            if (job == null) job = piece;
            else if (piece != null) job.statePosList.addAll(piece.statePosList);
        } finally {
            current = null;
        }
    }

    private void publish() {
        int cost = energy - BuildingUtils.getEnergyStored(shadow);
        int balance = BuildingUtils.getEnergyStored(tool);
        if (cost > balance || !valid()) {
            player.displayClientMessage(Component.translatable("bp.pasteCancelled"), false);
            return;
        }
        UUID id = job == null ? UUID.randomUUID() : job.buildUUID;
        if (job != null) {
            job.gadget = tool;
            job.originalSize = job.statePosList.size();
            ServerTickHandler.buildMap.put(id, job);
            active.put(job, delivery);
            PastePayments.register(player, tool, id, cost);
            if (cost > 0) tool.set(BG2DataComponents.FORGE_ENERGY, balance - cost);
        }
        DecorPlacement.enqueue(player, tool, special, id);
        // Frames and curves are paid outside the BG2 block queue.
        if (!extras.isEmpty())
            MeSupply.beforePlacement(player, tool, RailPlan.inherit(source, extras), origin, replace, false);
        if (source instanceof RailPlan plan) Rails.schedule(player, tool, plan, origin, id);
        if (job != null || source instanceof RailPlan)
            GadgetUtils.addToUndoList(level, tool, new ArrayList<>(), id);
        player.swing(hand, true);
    }

    public static boolean planning(ItemStack tool) { return current != null && current.shadow == tool; }

    public static FakeRenderingWorld world(ItemStack tool) { return planning(tool) ? current.world : null; }

    public static List<ItemStack> price(StatePos cell, BlockState state, Supplier<List<ItemStack>> original) {
        var task = current;
        boolean simple = !(cell instanceof LootCell) && (state.is(Blocks.STONE) || state.is(Blocks.DIRT)
                || state.is(Blocks.GRANITE) || state.is(Blocks.ANDESITE) || state.is(Blocks.DIORITE));
        if (simple && task.prices.containsKey(state)) return task.prices.get(state);
        var price = DecorPlacement.price(original.get(), task.shadow, cell, state);
        if (simple && price.size() == 1 && price.getFirst().is(state.getBlock().asItem())
                && price.getFirst().getCount() == 1 && price.getFirst().getComponentsPatch().isEmpty())
            task.prices.put(state, price);
        return price;
    }

    private static Object key(ItemStack item) {
        return item.getComponentsPatch().isEmpty() ? item.getItem() : List.of(item.getItem(), item.getComponentsPatch());
    }

    public static boolean stock(List<ItemStack> items, BooleanSupplier original) {
        if (items.isEmpty() || items.getFirst().isEmpty()) return original.getAsBoolean();
        var task = current;
        var cost = combined(items);
        for (var item : cost) {
            var key = key(item);
            int left = task.available.computeIfAbsent(key, ignored -> {
                int local = localCount(task.player, task.tool, item);
                return local + MeSupply.offered(task.player, task.shadow, item);
            });
            // A bound AE2 interface can supply items without exposing a countable inventory.
            if (left < item.getCount())
                return GadgetNBT.getBoundPos(task.shadow) != null && original.getAsBoolean();
        }
        for (var item : cost) {
            var key = key(item);
            task.available.put(key, task.available.get(key) - item.getCount());
            task.delivery.remaining.merge(key, item.getCount(), Integer::sum);
        }
        return true;
    }

    private static List<ItemStack> combined(List<ItemStack> cost) {
        if (cost.size() < 2) return cost;
        var grouped = new LinkedHashMap<Object, ItemStack>();
        for (var item : cost) {
            if (item.isEmpty()) continue;
            var existing = grouped.putIfAbsent(key(item), item.copy());
            if (existing != null) existing.grow(item.getCount());
        }
        return new ArrayList<>(grouped.values());
    }

    private static int localCount(ServerPlayer player, ItemStack tool, ItemStack item) {
        var data = BG2Data.get(player.server.overworld());
        var inventory = new TemplateInventory(tool, data, new GadgetStorage(tool, data));
        return TemplateInventory.available(player, inventory.boundHandler(player), item);
    }

    private static final class Delivery {
        final ServerLevel level;
        final UUID key = UUID.randomUUID();
        final List<ChunkPos> held = new ArrayList<>();
        final Map<Object,Integer> remaining = new HashMap<>();
        final Map<Object, Long> failedAt = new HashMap<>();
        int grace = 60;

        Delivery(ServerLevel level) { this.level = level; }

        void release() {
            for (var chunk : held) level.getChunkSource().removeRegionTicket(TICKET, chunk, 2, key);
            held.clear();
        }
    }

    public static boolean refill(ServerBuildList job, Player player, List<ItemStack> items) {
        var delivery = active.get(job);
        if (delivery == null || !(player instanceof ServerPlayer owner) || owner.level() != delivery.level) return false;
        boolean pulled = false;
        for (var item : combined(items)) {
            var key = key(item);
            int need = delivery.remaining.getOrDefault(key, 0);
            long now = delivery.level.getGameTime();
            if (need <= 0 || delivery.failedAt.getOrDefault(key, -1L) == now) continue;
            int local = items.size() == 1 && item.getCount() == 1 ? 0 : localCount(owner, job.gadget, item);
            if (local >= item.getCount()) continue;
            int amount = Math.min(need - local, item.getMaxStackSize());
            if (MeSupply.refill(owner, job.gadget, item, amount)) pulled = true;
            else delivery.failedAt.put(key, now);
        }
        return pulled;
    }

    public static void paid(ServerBuildList job, List<ItemStack> items) {
        var delivery = active.get(job);
        if (delivery != null) for (var item : items)
            delivery.remaining.computeIfPresent(key(item), (k, n) -> n - item.getCount());
    }
    // Ignore only connections derived from neighbours. Keep waterlogging and mod properties.
    // Filter before BG2 simulates material use and charges FE, including automatic ME supply.

    public static boolean sameFence(BlockState desired, BlockState current) {
        if (!current.is(desired.getBlock())) return false;
        if (desired.getBlock() instanceof WallBlock)
            return desired.setValue(WallBlock.UP, current.getValue(WallBlock.UP))
                    .setValue(WallBlock.NORTH_WALL, current.getValue(WallBlock.NORTH_WALL))
                    .setValue(WallBlock.SOUTH_WALL, current.getValue(WallBlock.SOUTH_WALL))
                    .setValue(WallBlock.WEST_WALL, current.getValue(WallBlock.WEST_WALL))
                    .setValue(WallBlock.EAST_WALL, current.getValue(WallBlock.EAST_WALL)) == current;
        return desired.setValue(CrossCollisionBlock.NORTH, current.getValue(CrossCollisionBlock.NORTH))
                .setValue(CrossCollisionBlock.SOUTH, current.getValue(CrossCollisionBlock.SOUTH))
                .setValue(CrossCollisionBlock.WEST, current.getValue(CrossCollisionBlock.WEST))
                .setValue(CrossCollisionBlock.EAST, current.getValue(CrossCollisionBlock.EAST)) == current;
    }



}
