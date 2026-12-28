package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.common.containers.TemplateManagerContainer;
import com.direwolf20.buildinggadgets2.common.network.handler.*;
import com.direwolf20.buildinggadgets2.setup.Registration;

import dk.blueprint.Blueprint;

import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(
        value = {PacketSendPaste.class, PacketSendCopyDataToServer.class},
        remap = false)
abstract class JsonMixin {
    @Inject(method = "lambda$handle$0", at = @At("HEAD"), cancellable = true)
    private static void validateDestination(
            IPayloadContext ctx, @Coerce Object payload, CallbackInfo info) {
        if (ctx.player().containerMenu instanceof TemplateManagerContainer menu
                && menu.getSlot(0).getItem().getItem() instanceof Blueprint.Gadget) {
            var target = menu.getSlot(1).getItem();
            if (!menu.stillValid(ctx.player())
                    || ctx.player().isSpectator()
                    || !(target.is(Items.PAPER) || target.is(Registration.Template.get())))
                info.cancel();
        }
    }
}
