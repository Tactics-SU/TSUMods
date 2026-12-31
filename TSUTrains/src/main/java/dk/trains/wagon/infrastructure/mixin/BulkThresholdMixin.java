package dk.trains.wagon.infrastructure.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.schedule.condition.ItemThresholdCondition;

import dk.trains.wagon.infrastructure.CargoRoute;

import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ItemThresholdCondition.class, remap = false)
abstract class BulkThresholdMixin {
    // Create 6.0.10 counts a slot only at exactly one full stack. Adjust its
    // running total after filtering, before both the display and comparison.
    @ModifyExpressionValue(
            method = "test",
            require = 1,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/logistics/filter/FilterItemStack;test(Lnet/"
                                        + "minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean tsu$countBulk(
            boolean matches,
            @Local Carriage carriage,
            @Local ItemStack stack,
            @Local(index = 6) boolean stacks,
            @Local(index = 7) LocalIntRef total) {
        if (matches
                && stacks
                && stack.getCount() > stack.getMaxStackSize()
                && CargoRoute.isBulkStack(carriage.storage, stack)) {
            total.set(total.get() + stack.getCount() / stack.getMaxStackSize());
        }
        return matches;
    }
}
