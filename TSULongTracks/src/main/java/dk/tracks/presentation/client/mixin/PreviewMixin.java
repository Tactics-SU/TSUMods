package dk.tracks.presentation.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackPlacement;
import dk.tracks.application.IGradedCurve;
import dk.tracks.domain.SmartGrade;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = TrackPlacement.class, remap = false)
abstract class PreviewMixin {
    @WrapOperation(method = "clientTick",
            at = @At(value = "INVOKE",
                    target = "Lnet/createmod/catnip/math/VecHelper;bezier("
                            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                            + "F)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 longTracks$bezier(Vec3 a, Vec3 b, Vec3 p, Vec3 q, float t, Operation<Vec3> original,
            @Local(index = 14) BezierConnection curve) {
        SmartGrade profile = ((IGradedCurve) curve).longTracks$grade().orElse(null);
        return profile == null ? original.call(a, b, p, q, t) : profile.sample(a, b, t, false);
    }

    @WrapOperation(method = "clientTick",
            at = @At(value = "INVOKE",
                    target = "Lnet/createmod/catnip/math/VecHelper;bezierDerivative("
                            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                            + "F)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 longTracks$bezierDerivative(Vec3 a, Vec3 b, Vec3 p, Vec3 q, float t, Operation<Vec3> original,
            @Local(index = 14) BezierConnection curve) {
        SmartGrade profile = ((IGradedCurve) curve).longTracks$grade().orElse(null);
        return profile == null ? original.call(a, b, p, q, t) : profile.sample(a, b, t, true);
    }
}
