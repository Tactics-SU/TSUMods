package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.simibubi.create.content.trains.track.BezierConnection;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;
import java.util.function.BiConsumer;

/** Кэш геометрии и расхода. Пересчитываем видимость только при изменении выбора. */
final class RailPreview {
    private final List<BezierConnection> curves;
    final List<BezierConnection> visible = new ArrayList<>();

    RailPreview(RailPlan plan) {
        curves = plan.arcs.stream().map(a -> CreateTracks.curve(a, BlockPos.ZERO)).toList();
    }

    private static void cost(BezierConnection curve, BiConsumer<BlockState, Integer> add) {
        add.accept(curve.getMaterial().getBlock().defaultBlockState(), curve.getTrackItemCost());
        if (curve.hasGirder) add.accept(CreateTracks.girder(), curve.getGirderItemCost());
    }

    void costs(BiConsumer<BlockState, Integer> add) {
        for (var curve : curves) cost(curve, add);
    }

    private static Set<BlockPos> positions(List<StatePos> cells) {
        var result = new HashSet<BlockPos>();
        for (var cell : cells) if (CreateTracks.track(cell.state)) result.add(cell.pos);
        return result;
    }

    void update(List<StatePos> model, List<StatePos> shown, BiConsumer<BlockState, Integer> removed) {
        var kept = positions(model);
        var drawn = positions(shown);
        visible.clear();
        for (var curve : curves) {
            var a = curve.bePositions.getFirst();
            var b = curve.bePositions.getSecond();
            if (!kept.contains(a) || !kept.contains(b)) cost(curve, removed);
            else if (drawn.contains(a) && drawn.contains(b)) visible.add(curve);
        }
    }
}
