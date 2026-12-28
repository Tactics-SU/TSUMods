package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import xfacthd.framedblocks.api.block.blockentity.FramedBlockEntity;
import xfacthd.framedblocks.api.block.blockentity.IFramedDoubleBlockEntity;
import xfacthd.framedblocks.api.camo.CamoContainer;
import xfacthd.framedblocks.api.camo.block.SimpleBlockCamoContainer;
import xfacthd.framedblocks.api.camo.empty.EmptyCamoContainer;
import xfacthd.framedblocks.common.FBContent;

import java.util.List;

/** Только обычные блочные покрытия, без жидкостей, содержимого и данных предметов. */
final class FrameDecor {
    // Adjustable panels inherit Block's no-op transforms. Their component blocks
    // store the direction in NULLABLE_FACE, which only handles rotation natively.
    static BlockState adjustFacing(BlockState state, boolean mirror,
            net.minecraft.world.level.block.Rotation rotation) {
        var face = xfacthd.framedblocks.api.block.FramedProperties.FACING_HOR;
        var optional = xfacthd.framedblocks.common.data.PropertyHolder.NULLABLE_FACE;
        boolean panel = state.getBlock() instanceof
                xfacthd.framedblocks.common.block.slab.FramedAdjustableDoublePanelBlock;
        if (!panel && !state.hasProperty(optional)) return null;
        var direction = panel ? state.getValue(face) : state.getValue(optional).toDirection();
        if (direction == null) return state;
        if (mirror && direction.getAxis() == net.minecraft.core.Direction.Axis.X)
            direction = direction.getOpposite();
        direction = rotation.rotate(direction);
        return panel ? state.setValue(face, direction) : state.setValue(optional,
                xfacthd.framedblocks.common.data.property.NullableDirection.fromDirection(direction));
    }

    // Some double frames encode the two halves in a fixed order (e.g. by side).
    // Compare the transformed halves to the new pair before assigning their camo.
    static boolean swaps(BlockState source, BlockState target,
            java.util.function.UnaryOperator<BlockState> transform) {
        // The panel's first layer follows FACING_HOR. The copycat variant's
        // synthetic SOLID_FACES mask does not mirror with its component block.
        if (source.getBlock() instanceof xfacthd.framedblocks.common.block.slab.FramedAdjustableDoublePanelBlock)
            return false;
        if (!(source.getBlock() instanceof xfacthd.framedblocks.common.block.IFramedDoubleBlock before)
                || !(target.getBlock() instanceof xfacthd.framedblocks.common.block.IFramedDoubleBlock after))
            return false;
        var oldPair = before.getBlockPair(source);
        var newPair = after.getBlockPair(target);
        return newPair.getA() != newPair.getB()
                && transform.apply(oldPair.getA()) == newPair.getB()
                && transform.apply(oldPair.getB()) == newPair.getA();
    }

    private static BlockState surface(CamoContainer<?, ?> camo) {
        return camo instanceof SimpleBlockCamoContainer block ? block.getState() : DecorCell.EMPTY;
    }

    static StatePos capture(StatePos cell, BlockEntity entity) {
        if (!(entity instanceof FramedBlockEntity frame)) return cell;
        var a = surface(frame.getCamo());
        var b = frame instanceof IFramedDoubleBlockEntity pair
                ? surface(pair.getCamoTwo()) : DecorCell.EMPTY;
        if (a.isAir() && b.isAir()) return cell;
        return new DecorCell(cell, a, b, List.of());
    }

    static CamoContainer<?, ?> camo(BlockState state) {
        return state.isAir() ? EmptyCamoContainer.EMPTY
                : new SimpleBlockCamoContainer(state, FBContent.FACTORY_BLOCK.get());
    }

    static boolean valid(BlockState state) {
        return state.isAir() || FBContent.FACTORY_BLOCK.get().isValidBlockInternal(state);
    }

    static boolean canApply(DecorCell d, BlockEntity entity) {
        if (!(entity instanceof FramedBlockEntity frame) || !frame.getCamo().isEmpty()) return false;
        if (frame instanceof IFramedDoubleBlockEntity pair) return pair.getCamoTwo().isEmpty();
        return d.second.isAir();
    }

    static void apply(DecorCell d, BlockEntity entity) {
        var frame = (FramedBlockEntity) entity;
        if (!d.first.isAir()) frame.setCamo(camo(d.first), false);
        if (!d.second.isAir()) frame.setCamo(camo(d.second), true);
    }
}
