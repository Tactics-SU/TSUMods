package su.tactics.tsuwrench.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import igentuman.nc.block.UniversalProcessorBlock;
import igentuman.nc.block_entity.GlobalBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsuwrench.BreakTransaction;

@Mixin(value = UniversalProcessorBlock.class, remap = false)
abstract class ProcessorDropsMixin {
    @WrapOperation(method = "onRemove", at = @At(value = "INVOKE", target =
            "Ligentuman/nc/block_entity/GlobalBlockEntity;drops()V", remap = false), require = 1, allow = 1)
    private void tsuwrench$contents(GlobalBlockEntity be, Operation<Void> original,
                                    BlockState state, Level level, BlockPos pos) {
        if (!BreakTransaction.suppressContents(level, pos, state, be)) original.call(be);
    }
}
