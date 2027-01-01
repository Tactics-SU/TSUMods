package su.tactics.tsuwrench.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import su.tactics.tsuwrench.mi.IndustrialPlacement;

@Mixin(value = CommonHooks.class, remap = false)
abstract class MiPlaceTransactionMixin {
    @WrapMethod(method = "onPlaceItemIntoWorld", require = 1, allow = 1)
    private static InteractionResult tsuwrench$packedPlacement(UseOnContext context, Operation<InteractionResult> original) {
        return IndustrialPlacement.place(context, () -> original.call(context));
    }
}
