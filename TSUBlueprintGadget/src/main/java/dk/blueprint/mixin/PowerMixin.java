package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import dk.blueprint.Construction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = BuildingUtils.class, remap = false)
abstract class PowerMixin {
    // Стоимость задаёт базовый режим. Энергия по-прежнему списывается с исходного стека.
    @Redirect(method = {"getEnergyCost", "useEnergy"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;getItem()Lnet/minecraft/world/item/Item;"))
    private static Item blueprint$cost(ItemStack tool) {
        return Construction.displayItem(tool);
    }
}
