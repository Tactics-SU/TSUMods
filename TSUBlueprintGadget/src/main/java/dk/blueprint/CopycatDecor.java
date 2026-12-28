package dk.blueprint;

import com.copycatsplus.copycats.foundation.copycat.ICopycatBlock;
import com.copycatsplus.copycats.foundation.copycat.ICopycatBlockEntity;
import com.copycatsplus.copycats.foundation.copycat.multistate.IMultiStateCopycatBlock;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/** Одноматериальные формы Copycats+. Полиблокам требуется отдельная карта частей. */
final class CopycatDecor {
    static boolean single(BlockState state) {
        return state.getBlock() instanceof ICopycatBlock
                && !(state.getBlock() instanceof IMultiStateCopycatBlock);
    }

    static StatePos capture(StatePos cell, BlockEntity entity) {
        if (!(entity instanceof ICopycatBlockEntity copy) || !copy.hasCustomMaterial()) return cell;
        return new DecorCell(cell, copy.getMaterial(), DecorCell.EMPTY, List.of());
    }

    static boolean canApply(DecorCell d, BlockEntity entity) {
        if (!(entity instanceof ICopycatBlockEntity copy) || copy.hasCustomMaterial()) return false;
        var frame = (ICopycatBlock) d.state.getBlock();
        var result = frame.getAcceptedBlockState(entity.getLevel(), entity.getBlockPos(),
                new ItemStack(d.first.getBlock()), Direction.UP);
        return result != null && result.is(d.first.getBlock());
    }

    static void apply(DecorCell d, BlockEntity entity) {
        var copy = (ICopycatBlockEntity) entity;
        copy.setMaterial(d.first);
        copy.setConsumedItem(new ItemStack(d.first.getBlock()));
    }
}
