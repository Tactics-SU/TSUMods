package dk.tracks.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.trains.track.BezierConnection;
import dk.tracks.SmartGrade;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.trains.track.TrackPlacement;

@Mixin(value = TrackPlacement.class, remap = false)
abstract class PreviewMixin {

    @WrapOperation(method = "clientTick", at = @At(value = "INVOKE",
            target = "Lnet/createmod/catnip/math/VecHelper;bezier(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;F)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 longTracks$bezier(Vec3 a, Vec3 b, Vec3 p, Vec3 q, float t,
            Operation<Vec3> original, @Local(index = 14) BezierConnection curve) {
        SmartGrade profile = SmartGrade.of(curve);
        return profile == null ? original.call(a,b,p,q,t) : profile.sample(a,b,t,false);
    }

    @WrapOperation(method = "clientTick", at = @At(value = "INVOKE",
            target = "Lnet/createmod/catnip/math/VecHelper;bezierDerivative(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;F)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 longTracks$bezierDerivative(Vec3 a, Vec3 b, Vec3 p, Vec3 q, float t,
            Operation<Vec3> original, @Local(index = 14) BezierConnection curve) {
        SmartGrade profile = SmartGrade.of(curve);
        return profile == null ? original.call(a,b,p,q,t) : profile.sample(a,b,t,true);
    }
}
