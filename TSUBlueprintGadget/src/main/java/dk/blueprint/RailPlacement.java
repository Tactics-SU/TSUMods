package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.events.ServerBuildList;
import com.direwolf20.buildinggadgets2.common.events.ServerTickHandler;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.simibubi.create.content.trains.track.*;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.PlayerInvWrapper;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.*;

final class RailPlacement {
    private static final List<RailPlacement> pending = new ArrayList<>();
    private static final Map<UUID, List<Repair>> repairs = new LinkedHashMap<>();
    private final ServerPlayer player;
    private final ServerLevel level;
    private final ServerBuildList job; // BG2 creates no job if both endpoints already exist.
    private final UUID id;
    private final BlockPos origin;
    private final GlobalPos bound;
    private final Direction side;
    private final RailChunks ends, path;
    private final Deque<RailPlan.Arc> remaining;
    private final Map<BlockPos, BlockState> states = new HashMap<>();
    private final Set<BlockPos> placed = new HashSet<>();
    private final Map<BlockPos, BlockState> existing = new HashMap<>();
    private final Map<String, Integer> failures = new LinkedHashMap<>();
    private int elapsed;
    private BezierConnection curve;
    private final Set<ChunkPos> chunks = new LinkedHashSet<>();
    private final List<BlockPos> raster = new ArrayList<>();

    private RailPlacement(ServerPlayer owner, ServerBuildList job, RailPlan plan, BlockPos origin,
                          ItemStack tool, UUID id) {
        this.player = owner;
        this.level = owner.serverLevel();
        this.job = job;
        this.origin = origin;
        this.id = id;
        ends = RailChunks.claim(owner, tool, origin);
        path = new RailChunks(level);
        bound = job == null ? GadgetNBT.getBoundPos(tool) : job.boundPos;
        int direction = GadgetNBT.getToolValue(tool, GadgetNBT.IntSettings.BIND_DIRECTION.getName());
        side = job != null ? job.getDirection() : direction < 0 ? null : Direction.from3DDataValue(direction);
        remaining = new ArrayDeque<>(plan.arcs);
        for (var arc : remaining) for (var end : List.of(arc.a(), arc.b())) states.put(end.pos(), null);
        for (var cell : plan) {
            if (!states.containsKey(cell.pos) || !CreateTracks.track(cell.state)) continue;
            states.put(cell.pos, cell.state);
            var pos = origin.offset(cell.pos);
            if (level.hasChunkAt(pos)) existing.put(pos, level.getBlockState(pos));
        }
    }

    static void enqueue(ServerPlayer owner, ServerBuildList job, RailPlan plan, BlockPos origin,
                        ItemStack tool, UUID id) {
        if (id != null && !owner.isSpectator())
            pending.add(new RailPlacement(owner, job, plan, origin, tool, id));
    }

    private void release() {
        ends.release();
        path.release();
    }

    static void clear() {
        pending.forEach(RailPlacement::release);
        pending.clear();
        repairs.clear();
        RailChunks.clear();
    }

    static void tick(ServerTickEvent.Post event) {
        RailChunks.tick();
        pending.removeIf(task -> {
            if (!task.done()) return false;
            task.release();
            return true;
        });
    }

    private boolean done() {
        if (player.isRemoved() || player.isSpectator() || player.level() != level) return true;
        if (job != null && ServerTickHandler.buildMap.containsKey(id)) return false;
        if (elapsed == 0 && job != null)
            for (var cell : job.actuallyBuildList) placed.add(cell.pos);
        if (++elapsed < 5) return false;
        // Bound both the work per tick and the time spent waiting for one span.
        for (int i = 0; i < 4 && !remaining.isEmpty(); i++) {
            var arc = remaining.getFirst();
            if (curve == null) {
                curve = CreateTracks.curve(arc, origin);
                var a = curve.bePositions.getFirst();
                chunks.add(new ChunkPos(a));
                chunks.add(new ChunkPos(curve.getKey()));
                for (var point : curve.rasterise().entrySet()) {
                    var pos = a.offset(point.getKey().getFirst(), Mth.floor(point.getValue()) + 1,
                            point.getKey().getSecond());
                    raster.add(pos);
                    chunks.add(new ChunkPos(pos));
                }
            }
            String error;
            if (!path.ready(chunks) || waiting(curve.bePositions.getFirst()) || waiting(curve.getKey())) {
                if (elapsed < 1200) return false;
                error = "railTimeout";
            } else error = connect(arc);
            if (error != null) failures.merge(error, 1, Integer::sum);
            remaining.removeFirst();
            curve = null;
            chunks.clear();
            raster.clear();
            path.release();
            elapsed = 5;
        }
        if (!remaining.isEmpty()) return false;
        failures.forEach((reason, count) -> player.displayClientMessage(
                Component.translatable("bp." + reason).append(" × " + count), false));
        return true;
    }

    private boolean waiting(BlockPos pos) {
        return level.getBlockState(pos).is(Registration.RenderBlock.get());
    }

    private static boolean allowed(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        return level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.mayInteract(player, pos) && !EventHooks.onBlockPlace(player,
                        BlockSnapshot.create(level.dimension(), level, pos), Direction.UP);
    }

    private boolean matches(BlockPos pos, RailPlan.End end) {
        var expected = states.get(end.pos());
        var state = level.getBlockState(pos);
        if (expected == null || !state.is(expected.getBlock())
                || state.getValue(TrackBlock.SHAPE) != expected.getValue(TrackBlock.SHAPE)) return false;
        if (placed.contains(pos)) return true;
        var before = existing.get(pos);
        if (before == null || !before.is(expected.getBlock())
                || before.getValue(TrackBlock.SHAPE) != expected.getValue(TrackBlock.SHAPE)) return false;
        // An empty joint is left after insufficient materials. Never overwrite another branch.
        if (!(level.getBlockEntity(pos) instanceof TrackBlockEntity joint)) return !state.getValue(TrackBlock.HAS_BE);
        var links = joint.getConnections().values();
        return links.isEmpty() || links.stream().anyMatch(link -> link.axes.getFirst().dot(end.axis()) < -.99999);
    }

    private static BezierConnection link(ServerLevel level, BlockPos a, BlockPos b) {
        return level.getBlockEntity(a) instanceof TrackBlockEntity te ? te.getConnections().get(b) : null;
    }

    static boolean missing(ServerLevel level, BlockPos a, BlockPos b) {
        return link(level, a, b) == null && link(level, b, a) == null;
    }

    private String connect(RailPlan.Arc arc) {
        var a = curve.bePositions.getFirst();
        var b = curve.bePositions.getSecond();
        var firstLink = link(level, a, b);
        var secondLink = link(level, b, a);
        if (firstLink != null || secondLink != null)
            return firstLink != null && secondLink != null && firstLink.hasGirder == curve.hasGirder
                    && firstLink.getMaterial() == curve.getMaterial()
                    && Objects.equals(arc.grade(), RailPlan.Grade.from(firstLink.write(a))) ? null : "railConflict";
        if (!matches(a, arc.a()) || !matches(b, arc.b())) return "railEnds";
        if (!allowed(player, a) || !allowed(player, b)) return "railDenied";
        for (var pos : raster) if (!allowed(player, pos)) return "railDenied";
        var payment = player.isCreative() ? List.<Draw>of() : payment();
        if (payment == null) return "railStock";
        var first = endpoint(level, a);
        var second = endpoint(level, b);
        if (first == null || second == null || !missing(level, a, b)) return "railConflict";
        if (!player.isCreative() && !pay(payment)) return "railStock";
        var reverse = curve.secondary();
        first.addConnection(curve);
        second.addConnection(reverse);
        first.setChanged();
        second.setChanged();
        if (!placed.contains(a) && !placed.contains(b)) {
            repairs.computeIfAbsent(id, k -> new ArrayList<>()).add(
                    new Repair(player.getUUID(), level.dimension(), curve, reverse, !player.isCreative()));
            if (repairs.size() > 128) repairs.remove(repairs.keySet().iterator().next());
        }
        return null;
    }

    private record Repair(UUID owner, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                          BezierConnection forward, BezierConnection reverse, boolean paid) {}

    static boolean undo(ServerPlayer player, UUID id) {
        var level = player.serverLevel();
        var list = repairs.getOrDefault(id, List.of());
        for (var repair : list) {
            var a = repair.forward.bePositions.getFirst();
            var b = repair.forward.getKey();
            if (!repair.owner.equals(player.getUUID()) || level.dimension() != repair.dimension
                    || !level.hasChunkAt(a) || !level.hasChunkAt(b)
                    || link(level, a, b) != repair.forward || link(level, b, a) != repair.reverse
                    || !allowed(player, a) || !allowed(player, b)) {
                player.displayClientMessage(Component.translatable("bp.railConflict"), false);
                return false;
            }
        }
        pending.removeIf(task -> {
            if (!task.id.equals(id) || task.player != player) return false;
            task.release();
            return true;
        });
        repairs.remove(id);
        for (var repair : list) {
            var a = repair.forward.bePositions.getFirst();
            var b = repair.forward.getKey();
            ((TrackBlockEntity) level.getBlockEntity(a)).removeConnection(b);
            ((TrackBlockEntity) level.getBlockEntity(b)).removeConnection(a);
            if (repair.paid) repair.forward.addItemsToPlayer(player);
        }
        return true;
    }

    private static TrackBlockEntity endpoint(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!state.getValue(TrackBlock.HAS_BE))
            level.setBlockAndUpdate(pos, state.setValue(TrackBlock.HAS_BE, true));
        return level.getBlockEntity(pos) instanceof TrackBlockEntity te ? te : null;
    }

    private List<ItemStack> cost() {
        var cost = new ArrayList<ItemStack>();
        cost.add(curve.getMaterial().asStack(curve.getTrackItemCost()));
        if (curve.hasGirder) cost.add(new ItemStack(CreateTracks.girder().getBlock(), curve.getGirderItemCost()));
        return cost;
    }

    private record Draw(IItemHandler handler, int slot, ItemStack stack) {}

    // BG2 1.3.9 expects each entry to fit a single slot. Keep its AE2 path when
    // possible, otherwise reserve the exact per-slot amounts for both materials.
    private List<Draw> payment() {
        if (BuildingUtils.removeStacksFromInventory(player, cost(), true, bound, side)) return List.of();
        var sources = new ArrayList<IItemHandler>();
        if (bound != null) {
            var handler = BuildingUtils.getHandlerFromBound(player, bound, side);
            if (handler != null) sources.add(handler);
        }
        MeSupply.equippedBackpacks(player, sources);
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            var stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            var bag = stack.getCapability(Capabilities.ItemHandler.ITEM);
            if (bag != null) sources.add(bag);
        }
        sources.add(new PlayerInvWrapper(inv));
        var draws = new ArrayList<Draw>();
        for (var item : cost()) {
            int need = item.getCount();
            for (var handler : sources) {
                for (int slot = 0; slot < handler.getSlots() && need > 0; slot++) {
                    if (!ItemStack.isSameItem(handler.getStackInSlot(slot), item)) continue;
                    var take = handler.extractItem(slot, need, true);
                    if (take.isEmpty() || !ItemStack.isSameItem(take, item) || take.getCount() > need) continue;
                    draws.add(new Draw(handler, slot, take.copy()));
                    need -= take.getCount();
                }
                if (need == 0) break;
            }
            if (need != 0) return null;
        }
        return draws;
    }

    private boolean pay(List<Draw> draws) {
        if (draws.isEmpty()) return BuildingUtils.removeStacksFromInventory(player, cost(), false, bound, side);
        var paid = new ArrayList<ItemStack>();
        for (var draw : draws) {
            var result = draw.handler.extractItem(draw.slot, draw.stack.getCount(), false);
            if (!result.isEmpty()) paid.add(result);
            if (!ItemStack.matches(result, draw.stack)) {
                for (var stack : paid) player.getInventory().placeItemBackInInventory(stack);
                return false;
            }
        }
        return true;
    }
}
