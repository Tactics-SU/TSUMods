package lab.craftoria.roxycompat.mixin;

import me.cortex.nvidium.Nvidium;
import me.cortex.nvidium.RenderPipeline;
import me.cortex.nvidium.compat.SecondaryRenderContext;
import me.cortex.voxy.client.core.IGetVoxyRenderSystem;
import me.cortex.voxy.client.core.util.IrisUtil;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.minecraft.client.Minecraft;
import net.rasanovum.roxy.bridge.RoxyFramebufferBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RenderPipeline.class, remap = false)
abstract class AcediumFrameMixin {
    @Inject(method = "renderFrame(Lnet/caffeinemc/mods/sodium/client/render/viewport/Viewport;Lnet/caffeinemc/mods/sodium/client/render/chunk/ChunkRenderMatrices;DDD)V",
            at = @At("RETURN"), require = 1, remap = false)
    private void tsu$drawVoxy(Viewport viewport, ChunkRenderMatrices matrices, double x, double y, double z, CallbackInfo ci) {
        if (!Nvidium.IS_ENABLED || SecondaryRenderContext.isActive() || IrisUtil.irisShadowActive()) return;
        var mc = Minecraft.getInstance();
        if (!((Object) mc.levelRenderer instanceof IGetVoxyRenderSystem access)) return;
        var renderer = access.voxy$getRenderSystem();
        if (renderer == null) return;
        var voxyViewport = renderer.setupViewport(matrices, x, y, z);
        if (voxyViewport == null) return;

        // The bridge packs the framebuffer ID into the low 32 bits of the restore token.
        long framebuffer = RoxyFramebufferBridge.prepareVoxySource();
        try {
            if ((int) framebuffer == 0) mc.getMainRenderTarget().bindWrite(false);
            RoxyFramebufferBridge.useMainColorAttachment();
            renderer.renderOpaque(voxyViewport);
        } finally {
            RoxyFramebufferBridge.restoreFramebuffer(framebuffer);
        }
    }
}
