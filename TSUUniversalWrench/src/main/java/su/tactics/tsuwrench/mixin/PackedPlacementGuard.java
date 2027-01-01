package su.tactics.tsuwrench.mixin;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import su.tactics.tsuwrench.IndustrialCompatibility;
import su.tactics.tsuwrench.TsuWrench;
import su.tactics.tsuwrench.mi.IndustrialMachineAdapter;

/** An item from an earlier installation must not fall through to unprotected vanilla placement. */
@Mixin(BlockItem.class)
abstract class PackedPlacementGuard {
    @Inject(method = "place", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void tsuwrench$checkPackedItem(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> result) {
        var stack = context.getItemInHand();
        var data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
        if (data == null || !data.contains(IndustrialMachineAdapter.FORMAT)) return;
        try {
            if (IndustrialCompatibility.mi() && IndustrialMachineAdapter.packed(stack)) return;
        } catch (RuntimeException | LinkageError incompatible) {
            TsuWrench.LOG.warn("Incompatible industrial placement; retaining the packed item", incompatible);
        }
        result.setReturnValue(InteractionResult.FAIL);
    }
}
