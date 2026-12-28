package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.events.ServerBuildList;
import com.direwolf20.buildinggadgets2.common.events.ServerTickHandler;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.*;

/** У BG2 есть две проверки цены: при создании задания и непосредственно
 * при установке. На обоих этапах обшивка и основа оплачиваются вместе. */
public final class DecorPlacement {
    private static final Map<ServerBuildList, DecorPlacement> JOBS = new IdentityHashMap<>();
    private final Map<BlockPos, LootCell> cells = new LinkedHashMap<>();
    private final Set<BlockPos> pairs = new HashSet<>();
    private final Map<BlockPos, Long> waits = new HashMap<>();
    private final ServerPlayer player;
    private int elapsed;
    private int failed;

    private DecorPlacement(ServerPlayer owner) {
        this.player = owner;
    }

    public static void enqueue(Player player, ItemStack tool, List<StatePos> model, UUID id) {
        if (!Blueprint.supportsPaste(tool) || !(player instanceof ServerPlayer owner))
            return;
        var job = ServerTickHandler.buildMap.get(id);
        var task = new DecorPlacement(owner);
        for (var cell : model) {
            if (job != null && cell instanceof LootCell d) task.cells.put(job.lookingAt.offset(cell.pos), d);
            if (tool.getItem() instanceof Blueprint.Gadget && PairedBlocks.primary(cell.state))
                task.pairs.add(job == null ? cell.pos : job.lookingAt.offset(cell.pos));
        }
        if (job == null) task.warnPairs();
        else if (!task.cells.isEmpty() || !task.pairs.isEmpty()) JOBS.put(job, task);
    }

    private void warnPairs() {
        if (!pairs.isEmpty())
            player.displayClientMessage(Component.translatable("bp.pairMissing", pairs.size()), false);
    }

    // Две попытки BG2 могут пройти за один тик, пока вместо опоры ещё RenderBlock.
    public static boolean waitForSupport(ServerBuildList job, BlockPos pos, StatePos cell) {
        var state = cell.state;
        if (!(state.getBlock() instanceof net.minecraft.world.level.block.SignBlock)
                && !PairedBlocks.primary(state)) return false;
        var task = JOBS.get(job);
        if (task == null || state.canSurvive(job.level, pos)) return false;
        boolean rendering = false;
        for (var side : net.minecraft.core.Direction.values())
            if (job.level.getBlockState(pos.relative(side)).is(Registration.RenderBlock.get())) {
                rendering = true;
                break;
            }
        if (!rendering) return false;
        long tick = job.level.getGameTime();
        if (tick >= task.waits.computeIfAbsent(pos, ignored -> tick + 80)) return false;
        job.statePosList.add(cell);
        return true;
    }

    public static boolean plannedPair(ServerBuildList job, BlockPos pos) {
        var task = JOBS.get(job);
        return task != null && task.pairs.contains(pos);
    }

    public static List<ItemStack> price(List<ItemStack> base, ServerBuildList job,
            BlockPos pos, BlockState state) {
        var task = JOBS.get(job);
        return price(base, job.gadget, task == null ? null : task.cells.get(pos), state);
    }

    public static List<ItemStack> price(List<ItemStack> base, ItemStack tool,
            StatePos cell, BlockState state) {
        if (!Blueprint.supportsPaste(tool)) return base;
        // Добыча кровати привязана к изголовью, в очередь попадает изножье.
        if (tool.getItem() instanceof Blueprint.Gadget && state.getBlock() instanceof net.minecraft.world.level.block.BedBlock
                && PairedBlocks.primary(state)) return new ArrayList<>(List.of(new ItemStack(state.getBlock())));
        var d = cell instanceof DecorCell decor ? decor : null;
        if (d != null && !d.parts.isEmpty() && state.is(d.state.getBlock())) {
            var stack = DomumDecor.stack(d);
            stack.setCount(MaterialFilter.units(state));
            return new ArrayList<>(List.of(stack));
        }
        if (d == null && !base.isEmpty()) return base;
        var result = new ArrayList<ItemStack>(base);
        if (result.isEmpty()) {
            if (!DecorCell.copycat(state) || state.getBlock().asItem().getDefaultInstance().isEmpty())
                return base;
            result.add(new ItemStack(state.getBlock(), MaterialFilter.units(state)));
        }
        if (d != null && state.is(d.state.getBlock())) result.addAll(d.cost());
        return result;
    }

    static void clear() {
        JOBS.clear();
    }

    static void tick(ServerTickEvent.Post event) {
        JOBS.entrySet().removeIf(entry -> entry.getValue().done(entry.getKey()));
    }

    private boolean done(ServerBuildList job) {
        if (player.isRemoved() || player.level() != job.level) return true;
        if (ServerTickHandler.buildMap.containsKey(job.buildUUID)) return false;
        if (elapsed == 0) {
            var paid = new HashSet<BlockPos>();
            for (var cell : job.actuallyBuildList) paid.add(cell.pos);
            // Никогда не изменяем существующий блок, пропущенный BG2.
            cells.keySet().retainAll(paid);
            pairs.removeAll(paid);
            warnPairs();
        }
        if (++elapsed % 5 != 0) return false;
        var level = player.serverLevel();
        for (var it = cells.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            var pos = entry.getKey();
            var d = entry.getValue();
            if (!level.hasChunkAt(pos) || level.getBlockState(pos).is(Registration.RenderBlock.get())) {
                if (elapsed < 1200) continue;
                failed++;
            } else {
                if (!level.getBlockState(pos).is(d.state.getBlock())) failed++;
                else {
                    if (d instanceof DecorCell decor) {
                        var entity = level.getBlockEntity(pos);
                        if (decor.canApply(entity)) {
                            decor.apply(entity);
                            var state = level.getBlockState(pos);
                            level.sendBlockUpdated(pos, state, state, 3);
                        } else failed++;
                    }
                    if (d.loot != null && !LootPlacement.apply(player, pos, d)) failed++;
                }
            }
            it.remove();
        }
        if (!cells.isEmpty()) return false;
        if (failed != 0)
            player.displayClientMessage(Component.translatable("blueprint_gadget.decor_failed", failed), false);
        return true;
    }
}
