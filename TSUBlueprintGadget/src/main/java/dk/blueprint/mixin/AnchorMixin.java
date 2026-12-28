package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.common.network.handler.PacketAnchor;
import dk.blueprint.Construction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = PacketAnchor.class, remap = false)
abstract class AnchorMixin {
    // BG2 запоминает список клеток якоря только у строителя и обменника.
    @Redirect(method = "lambda$handle$1", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;getItem()Lnet/minecraft/world/item/Item;"))
    private static Item blueprint$anchor(ItemStack tool) {
        return Construction.displayItem(tool);
    }
}
