package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.common.containers.TemplateManagerContainer;
import com.direwolf20.buildinggadgets2.common.network.data.UpdateTemplateManagerPayload;
import com.direwolf20.buildinggadgets2.common.network.handler.PacketUpdateTemplateManager;

import dk.blueprint.*;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PacketUpdateTemplateManager.class, remap = false)
abstract class ManagerMixin {
    // Intercept on the server thread before BG2 changes the name or consumes paper.
    @Inject(method = "lambda$handle$0", at = @At("HEAD"), cancellable = true)
    private static void manager(
            IPayloadContext ctx, UpdateTemplateManagerPayload msg, CallbackInfo info) {
        if (ctx.player() instanceof ServerPlayer p
                && p.containerMenu instanceof TemplateManagerContainer menu) {
            var stack = menu.getSlot(0).getItem();
            if (!(stack.getItem() instanceof Blueprint.Gadget)) return;
            info.cancel();
            if (menu.stillValid(p)
                    && menu.getTe().getBlockPos().equals(msg.blockPos())
                    && (msg.mode() == 0 || msg.mode() == 1)) Library.open(p, stack, msg.mode());
        }
    }
}
