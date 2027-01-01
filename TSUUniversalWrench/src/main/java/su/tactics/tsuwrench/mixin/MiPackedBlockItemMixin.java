package su.tactics.tsuwrench.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsuwrench.mi.IndustrialMachineAdapter;

@Mixin(BlockItem.class)
abstract class MiPackedBlockItemMixin {
    @WrapOperation(method = "updateBlockEntityComponents", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/block/entity/BlockEntity;applyComponentsFromItemStack(Lnet/minecraft/world/item/ItemStack;)V"), require = 1, allow = 1)
    private static void tsuwrench$inventoryOnlyLimit(BlockEntity be, ItemStack stack, Operation<Void> original) {
        if (IndustrialMachineAdapter.preserveOrientation(be, stack)) {
            // Vanilla otherwise retains the explicit item-only stack limit in the placed BE's patch.
            var placementStack = stack.copy();
            placementStack.set(DataComponents.MAX_STACK_SIZE, stack.getPrototype().get(DataComponents.MAX_STACK_SIZE));
            original.call(be, placementStack);
        } else {
            original.call(be, stack);
        }
    }
}
