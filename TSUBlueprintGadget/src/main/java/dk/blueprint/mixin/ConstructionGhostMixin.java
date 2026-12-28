package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.client.renderer.VBORenderer;
import dk.blueprint.Construction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = VBORenderer.class, remap = false)
abstract class ConstructionGhostMixin {
    @org.spongepowered.asm.mixin.injection.Inject(method = "buildRender", at = @At("HEAD"), cancellable = true)
    private static void blueprint$terrain(net.neoforged.neoforge.client.event.RenderLevelStageEvent event,
            net.minecraft.world.entity.player.Player player, ItemStack stack,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (dk.blueprint.GadgetMode.TERRAIN.matches(stack)) {
            dk.blueprint.TerrainScreen.preview(event.getPoseStack(), player, stack);
            ci.cancel();
        }
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "drawRender", at = @At("HEAD"), cancellable = true)
    private static void blueprint$skipTerrain(net.neoforged.neoforge.client.event.RenderLevelStageEvent event,
            net.minecraft.world.entity.player.Player player, ItemStack stack,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (dk.blueprint.GadgetMode.TERRAIN.matches(stack)) ci.cancel();
    }

    @Redirect(method = "drawCopyBox", at = @At(value = "INVOKE",
            target = "Lcom/direwolf20/buildinggadgets2/client/renderer/MyRenderMethods;renderCopy(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Ljava/awt/Color;)V"))
    private static void blueprint$bounds(com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.core.BlockPos a,
            net.minecraft.core.BlockPos b, java.awt.Color color) {
        if (!dk.blueprint.BoundsScreen.preview(pose))
            com.direwolf20.buildinggadgets2.client.renderer.MyRenderMethods.renderCopy(pose, a, b, color);
    }

    @Redirect(method = {"buildRender", "shouldUpdateRender", "drawRender"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;getItem()Lnet/minecraft/world/item/Item;"))
    private static Item blueprint$preview(ItemStack stack) {
        return Construction.displayItem(stack);
    }
}
