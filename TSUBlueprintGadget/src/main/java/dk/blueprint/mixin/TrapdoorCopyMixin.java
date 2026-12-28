package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.util.modes.Copy;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = Copy.class, remap = false)
abstract class TrapdoorCopyMixin {
    // BG2 strips OPEN from all blocks. Preserve the pose of decorative trapdoors
    // without restoring transient redstone power or bypassing the other filters.
    @WrapOperation(
            method = "lambda$collectWorld$0",
            at = @At(value = "INVOKE",
                    target = "Lcom/direwolf20/buildinggadgets2/util/GadgetUtils;cleanBlockState(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private static BlockState preserveTrapdoor(BlockState state, Operation<BlockState> clean) {
        var result = clean.call(state);
        if (!result.is(state.getBlock())) return result;
        var block = state.getBlock();
        if (block instanceof TrapDoorBlock || block instanceof FenceGateBlock)
            return result.setValue(BlockStateProperties.OPEN, state.getValue(BlockStateProperties.OPEN));
        if (block instanceof CandleBlock || block instanceof CampfireBlock)
            return result.setValue(BlockStateProperties.LIT, state.getValue(BlockStateProperties.LIT));
        return result;
    }
}
