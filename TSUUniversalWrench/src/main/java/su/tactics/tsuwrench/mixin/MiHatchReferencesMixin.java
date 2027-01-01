package su.tactics.tsuwrench.mixin;

import aztech.modern_industrialization.machines.multiblocks.MultiblockMachineBlockEntity;
import aztech.modern_industrialization.machines.multiblocks.ShapeMatcher;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsuwrench.mi.HatchReferences;

@Mixin(value = MultiblockMachineBlockEntity.class, remap = false)
abstract class MiHatchReferencesMixin {
    @WrapOperation(method = "link", at = @At(value = "INVOKE", target =
            "Laztech/modern_industrialization/machines/multiblocks/MultiblockMachineBlockEntity;onRematch(Laztech/modern_industrialization/machines/multiblocks/ShapeMatcher;)V"), require = 1, allow = 1)
    private void tsuwrench$rememberNativeReferences(MultiblockMachineBlockEntity controller, ShapeMatcher matcher,
                                                   Operation<Void> original) {
        original.call(controller, matcher);
        HatchReferences.afterRematch(controller, matcher);
    }
}
