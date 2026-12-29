package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.client.renderer.VBORenderer;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2DataClient;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;

import dk.blueprint.Blueprint;
import dk.blueprint.RailPlan;
import dk.blueprint.RailRenderer;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = VBORenderer.class, remap = false)
abstract class RailGhostMixin {
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "drawRender",
            at = @At(value = "INVOKE", target = "Lcom/direwolf20/buildinggadgets2/util/GadgetNBT;getAnchorPos(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/core/BlockPos;"))
    private static net.minecraft.core.BlockPos blueprint$previewAnchor(net.minecraft.core.BlockPos anchor) {
        return dk.blueprint.OffsetScreen.anchor(anchor);
    }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "drawRender",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;offset(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/core/BlockPos;"))
    private static net.minecraft.core.BlockPos blueprint$origin(net.minecraft.core.BlockPos origin,
            RenderLevelStageEvent event, Player player, ItemStack stack) {
        return dk.blueprint.OffsetScreen.origin(stack, origin);
    }

    // At this point BG2 accepted the target and finished drawing its cached block models.
    @Inject(method = "drawRender", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V",
            ordinal = 0, shift = At.Shift.AFTER))
    private static void drawTurns(RenderLevelStageEvent event, Player player, ItemStack stack,
            CallbackInfo ci) {
        if (Blueprint.supportsPaste(stack)
                && BG2DataClient.getLookupFromUUID(GadgetNBT.getUUID(stack)) instanceof RailPlan plan && !RailPlan.blocked(plan))
            RailRenderer.ghost(event, player, stack, plan);
    }
}
