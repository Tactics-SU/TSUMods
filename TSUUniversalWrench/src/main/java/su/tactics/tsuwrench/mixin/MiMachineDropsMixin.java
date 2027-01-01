package su.tactics.tsuwrench.mixin;

import aztech.modern_industrialization.machines.MachineBlock;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsuwrench.BreakTransaction;
import su.tactics.tsuwrench.mi.IndustrialPlacement;

@Mixin(value = MachineBlock.class, remap = false)
abstract class MiMachineDropsMixin {
    @WrapOperation(method = "onRemove", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/Level;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"), require = 1, allow = 1)
    private BlockEntity tsuwrench$skipContentsBranch(Level level, BlockPos pos, Operation<BlockEntity> original,
                                                     BlockState state) {
        var be = original.call(level, pos);
        return BreakTransaction.suppressContents(level, pos, state, be) || IndustrialPlacement.suppressProvisional(level, pos, be)
                ? null : be;
    }
}
