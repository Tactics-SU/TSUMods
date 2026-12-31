package dk.tracks.presentation.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackRenderer;
import dk.tracks.presentation.client.CurveRenderer;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = TrackRenderer.class, remap = false)
abstract class TrackRendererMixin {
    // Suppress only the block-entity pass, leaving previews and the graph pass intact.
    @Inject(method = "lambda$renderSafe$0", at = @At("HEAD"), cancellable = true)
    private static void longTracks$skipBlockPass(
            Level level, PoseStack pose, VertexConsumer vertices, BezierConnection curve, CallbackInfo ci) {
        if (CurveRenderer.managed(curve)) {
            ci.cancel();
        }
    }
}
