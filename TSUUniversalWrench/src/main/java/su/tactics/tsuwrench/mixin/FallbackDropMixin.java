package su.tactics.tsuwrench.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import su.tactics.tsuwrench.FallbackDrop;

@Mixin(ItemEntity.class)
abstract class FallbackDropMixin {
    @Inject(method = "isMergable", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void tsuwrench$keepSingle(CallbackInfoReturnable<Boolean> cir) {
        if (FallbackDrop.isMarked((ItemEntity) (Object) this)) cir.setReturnValue(false);
    }

    @WrapOperation(method = "playerTouch", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"), require = 1, allow = 1)
    private boolean tsuwrench$pickup(Inventory inventory, ItemStack stack, Operation<Boolean> original) {
        // Even a later pickup, not just immediate delivery, can delete a stack with full creative Inventory.add().
        return FallbackDrop.isMarked((ItemEntity) (Object) this)
                ? FallbackDrop.insertPickup(inventory, stack) : original.call(inventory, stack);
    }
}
