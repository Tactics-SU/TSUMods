package dk.tracks.infrastructure.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.trains.track.BezierConnection;
import dk.tracks.domain.SmartGrade;
import dk.tracks.infrastructure.create.CurveGrades;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.simibubi.create.content.trains.track.BezierConnection$Bezierator", remap = false)
abstract class SegmentMixin {
    @Unique private SmartGrade longTracks$profile;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void longTracks$init(BezierConnection curve, Vec3 origin, CallbackInfo ci) {
        longTracks$profile = CurveGrades.of(curve);
    }

    @WrapOperation(method = "next",
            at = @At(value = "INVOKE",
                    target = "Lnet/createmod/catnip/math/VecHelper;bezier("
                            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                            + "F)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 longTracks$bezier(Vec3 a, Vec3 b, Vec3 p, Vec3 q, float t, Operation<Vec3> original) {
        SmartGrade profile = longTracks$profile;
        return profile == null ? original.call(a, b, p, q, t) : profile.sample(a, b, t, false);
    }

    @WrapOperation(method = "next",
            at = @At(value = "INVOKE",
                    target = "Lnet/createmod/catnip/math/VecHelper;bezierDerivative("
                            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;"
                            + "F)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 longTracks$bezierDerivative(Vec3 a, Vec3 b, Vec3 p, Vec3 q, float t, Operation<Vec3> original) {
        SmartGrade profile = longTracks$profile;
        return profile == null ? original.call(a, b, p, q, t) : profile.sample(a, b, t, true);
    }
}
