package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.events.ServerBuildList;
import com.direwolf20.buildinggadgets2.common.events.ServerTickHandler;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.simibubi.create.content.trains.track.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.*;

/** Ждём завершения анимации BG2. Новая дуга может продолжить существующую. */
final class RailPlacement {
    private static final List<RailPlacement> pending = new ArrayList<>();

    private final ServerPlayer player;
    private final ServerBuildList job;
    private static final int TIMEOUT_TICKS = 1200;
    private final List<RailPlan.Arc> remaining;
    private final Map<BlockPos, BlockState> states = new HashMap<>();
    private final Set<BlockPos> placed = new HashSet<>();
    private final Map<BlockPos, TrackBlockEntity> existing = new HashMap<>();
    private int elapsed;
    private int failed;

    private RailPlacement(ServerPlayer owner, ServerBuildList job, RailPlan plan) {
        this.player = owner;
        this.job = job;
        remaining = new ArrayList<>(plan.arcs);
        for (var cell : plan) {
            if (!CreateTracks.track(cell.state)) continue;
            states.put(cell.pos, cell.state);
            var pos = job.lookingAt.offset(cell.pos);
            if (owner.serverLevel().hasChunkAt(pos)
                    && owner.serverLevel().getBlockEntity(pos) instanceof TrackBlockEntity track)
                existing.put(pos, track);
        }
    }

    static void enqueue(ServerPlayer owner, ServerBuildList job, RailPlan plan) {
        pending.add(new RailPlacement(owner, job, plan));
    }

    static void clear() {
        pending.clear();
    }

    static void tick(ServerTickEvent.Post event) {
        pending.removeIf(task -> task.done());
    }

    private boolean done() {
        if (player.isRemoved() || player.level() != job.level) return true;
        if (ServerTickHandler.buildMap.containsKey(job.buildUUID)) return false;
        if (elapsed == 0) {
            for (var cell : job.actuallyBuildList) placed.add(cell.pos);
        }
        // Render blocks in different chunks can finish on different ticks.
        // Retry only unfinished pairs, never an already paid or rejected turn.
        if (++elapsed % 5 != 0) return false;
        var level = player.serverLevel();
        var origin = job.lookingAt;
        for (var it = remaining.iterator(); it.hasNext(); ) {
            var arc = it.next();
            var from = origin.offset(arc.a().pos());
            var to = origin.offset(arc.b().pos());
            if (!placed.contains(from) && !placed.contains(to)) {
                failed++;
            } else if (waiting(level, from) || waiting(level, to)) {
                if (elapsed < TIMEOUT_TICKS) continue;
                failed++;
            } else if (!matches(level, from, arc.a())
                    || !matches(level, to, arc.b())
                    || !connect(level, CreateTracks.curve(arc, origin))) {
                failed++;
            }
            it.remove();
        }
        if (!remaining.isEmpty()) return false;
        if (failed > 0)
            player.displayClientMessage(Component.translatable("blueprint_gadget.rails_failed", failed), false);
        return true;
    }

    private static boolean waiting(ServerLevel level, BlockPos pos) {
        return !level.hasChunkAt(pos) || level.getBlockState(pos).is(Registration.RenderBlock.get());
    }

    private boolean matches(ServerLevel level, BlockPos pos, RailPlan.End end) {
        var expected = states.get(end.pos());
        if (expected == null || !level.hasChunkAt(pos) || !level.mayInteract(player, pos)) return false;
        var state = level.getBlockState(pos);
        if (!state.is(expected.getBlock())
                || state.getValue(TrackBlock.SHAPE) != expected.getValue(TrackBlock.SHAPE)) return false;
        if (placed.contains(pos)) return true;

        // Only extend the same joint that existed before BG2 started, on its opposite side.
        var joint = existing.get(pos);
        if (joint == null || level.getBlockEntity(pos) != joint
                || joint.getConnections().values().stream()
                        .noneMatch(link -> link.axes.getFirst().dot(end.axis()) < -.99999)) return false;
        return !EventHooks.onBlockPlace(player, BlockSnapshot.create(level.dimension(), level, pos),
                Direction.UP);
    }

    private boolean connect(ServerLevel level, BezierConnection curve) {
        var a = curve.bePositions.getFirst();
        var b = curve.bePositions.getSecond();
        // Create размещает служебные блоки по растровой проекции дуги.
        for (var point : curve.rasterise().entrySet()) {
            var pos = a.offset(point.getKey().getFirst(), Mth.floor(point.getValue()) + 1,
                    point.getKey().getSecond());
            if (!level.hasChunkAt(pos) || !level.mayInteract(player, pos)
                    || EventHooks.onBlockPlace(player, BlockSnapshot.create(level.dimension(), level, pos),
                            Direction.UP)) return false;
        }
        var first = endpoint(level, a);
        var second = endpoint(level, b);
        if (first == null || second == null || first.getConnections().containsKey(b)
                || second.getConnections().containsKey(a)) return false;
        if (!player.isCreative() && (!pay(curve, true) || !pay(curve, false))) return false;
        first.addConnection(curve);
        second.addConnection(curve.secondary());
        first.setChanged();
        second.setChanged();
        return true;
    }

    private static TrackBlockEntity endpoint(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!state.getValue(TrackBlock.HAS_BE))
            level.setBlockAndUpdate(pos, state.setValue(TrackBlock.HAS_BE, true));
        return level.getBlockEntity(pos) instanceof TrackBlockEntity te ? te : null;
    }

    private boolean pay(BezierConnection curve, boolean simulate) {
        var cost = new ArrayList<ItemStack>();
        cost.add(curve.getMaterial().asStack(curve.getTrackItemCost()));
        if (curve.hasGirder)
            cost.add(new ItemStack(CreateTracks.girder().getBlock(), curve.getGirderItemCost()));
        return BuildingUtils.removeStacksFromInventory(
                player, cost, simulate, job.boundPos, job.getDirection());
    }
}
