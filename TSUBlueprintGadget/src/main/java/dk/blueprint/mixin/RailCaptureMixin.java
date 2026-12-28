package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.common.items.GadgetCopyPaste;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import dk.blueprint.Rails;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GadgetCopyPaste.class, remap = false)
abstract class RailCaptureMixin {
    @Inject(method = "buildAndStore", at = @At("RETURN"))
    private void captureRails(ItemActionContext context, ItemStack stack, CallbackInfo ci) {
        if (!dk.blueprint.Blueprint.supportsPaste(stack)) return;
        dk.blueprint.DecorData.capture(context, stack);
        dk.blueprint.LootCapture.capture(context, stack);
        if (Rails.enabled()) Rails.capture(context, stack);
    }
}
