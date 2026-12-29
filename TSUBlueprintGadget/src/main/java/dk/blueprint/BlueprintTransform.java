package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;

/** Eight orientations: optional X reflection followed by clockwise quarter turns. */
record BlueprintTransform(int code) {
    static final String KEY = "orientation";
    static final BlueprintTransform NONE = new BlueprintTransform(0);
    static final BlueprintTransform RIGHT = new BlueprintTransform(1);
    static final BlueprintTransform X = new BlueprintTransform(4);
    static final BlueprintTransform Z = new BlueprintTransform(6);

    boolean mirrored() { return (code & 4) != 0; }
    int turns() { return code & 3; }

    BlueprintTransform then(BlueprintTransform next) {
        int angle = next.turns() + (next.mirrored() ? -turns() : turns());
        return new BlueprintTransform(((code ^ next.code) & 4) | (angle & 3));
    }

    private Rotation rotation() {
        return switch (turns()) {
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    BlockPos pos(BlockPos p) {
        if (mirrored()) p = new BlockPos(-p.getX(), p.getY(), p.getZ());
        return p.rotate(rotation());
    }

    // Dense BG2 indices run X first, then Y, then Z. Includes empty pivot cells.
    int index(int i, BlockPos extent) {
        int width = extent.getX() + 1, height = extent.getY() + 1;
        int x = i % width, y = i / width % height, z = i / width / height;
        if (mirrored()) x = extent.getX() - x;
        int depth = extent.getZ() + 1;
        for (int n = 0; n < turns(); n++) {
            int oldX = x, oldWidth = width;
            x = depth - 1 - z;
            z = oldX;
            width = depth;
            depth = oldWidth;
        }
        return x + width * (y + height * z);
    }

    private Vec3 vector(Vec3 v) {
        if (mirrored()) v = new Vec3(-v.x, v.y, v.z);
        for (int n = 0; n < turns(); n++) v = new Vec3(-v.z, v.y, v.x);
        return v;
    }

    private RailPlan.End end(RailPlan.End e) {
        return new RailPlan.End(pos(e.pos()), vector(e.offset()), vector(e.axis()), vector(e.normal()));
    }

    BlockState state(BlockState state) {
        if (state.isAir()) return state;
        if (DecorCell.framed(state)) {
            var adjusted = FrameDecor.adjustFacing(state, mirrored(), rotation());
            if (adjusted != null) return adjusted;
        }
        if (code == Z.code) return reflect(state, Mirror.LEFT_RIGHT);
        if (mirrored()) state = reflect(state, Mirror.FRONT_BACK);
        return turns() == 0 ? state : state.rotate(rotation());
    }

    private static BlockState reflect(BlockState state, Mirror axis) {
        var result = state.mirror(axis);
        // A reflection swaps handedness even if the facing itself stays unchanged.
        if (!(state.getBlock() instanceof StairBlock)) return result;
        return result.setValue(StairBlock.SHAPE, switch (state.getValue(StairBlock.SHAPE)) {
            case INNER_LEFT -> StairsShape.INNER_RIGHT;
            case INNER_RIGHT -> StairsShape.INNER_LEFT;
            case OUTER_LEFT -> StairsShape.OUTER_RIGHT;
            case OUTER_RIGHT -> StairsShape.OUTER_LEFT;
            case STRAIGHT -> StairsShape.STRAIGHT;
        });
    }

    private StatePos cell(StatePos source) {
        var target = new StatePos(state(source.state), pos(source.pos));
        if (source instanceof FillCell marker) return new FillCell(target, marker.occupied);
        if (source instanceof LootCell loot && (loot.loot != null || loot.creativeOnly))
            target = loot.transformed(target, this);
        if (source instanceof DecorCell d)
            target = d.transformed(target, this::state);
        return target;
    }

    ArrayList<StatePos> apply(ArrayList<StatePos> cells) {
        if (code == 0 || cells.isEmpty() || RailPlan.blocked(cells)) return cells;
        // BG2's radial rotation keeps the old list order. Reindex from actual positions.
        var a = pos(cells.getFirst().pos);
        var b = pos(cells.getLast().pos);
        var min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()),
                Math.min(a.getZ(), b.getZ()));
        int width = Math.abs(a.getX() - b.getX()) + 1, height = Math.abs(a.getY() - b.getY()) + 1;
        var result = new ArrayList<StatePos>(java.util.Collections.nCopies(cells.size(), null));
        for (var source : cells) {
            var target = cell(source);
            var p = target.pos.subtract(min);
            result.set(p.getX() + width * (p.getY() + height * p.getZ()), target);
        }
        if (!(cells instanceof RailPlan plan)) return result;
        return new RailPlan(result, plan.arcs.stream().map(arc -> new RailPlan.Arc(
                end(arc.a()), end(arc.b()), arc.material(), arc.girder(), arc.smoothA(), arc.smoothB(), arc.grade())).toList());
    }

    CompoundTag apply(CompoundTag model) {
        if (model == null || code == 0) return model;
        return BG2Data.statePosListToNBTMapArray(apply(BG2Data.statePosListFromNBTMapArray(model)));
    }
}
