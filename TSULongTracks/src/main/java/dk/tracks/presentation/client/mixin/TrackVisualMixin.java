package dk.tracks.presentation.client.mixin;

import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackVisual;
import dk.tracks.presentation.client.CurveRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = TrackVisual.class, remap = false)
abstract class TrackVisualMixin {
    // Null is also Create's normal result for secondary connections.
    @Inject(method = "createInstance", at = @At("HEAD"), cancellable = true)
    private void longTracks$skipInstance(BezierConnection curve, CallbackInfoReturnable<?> result) {
        if (CurveRenderer.managed(curve)) {
            result.setReturnValue(null);
        }
    }
}
