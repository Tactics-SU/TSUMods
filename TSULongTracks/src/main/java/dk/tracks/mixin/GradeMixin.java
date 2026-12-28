package dk.tracks.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.trains.track.BezierConnection;
import dk.tracks.SmartGrade;
import dk.tracks.GradeSettings;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BezierConnection.class, remap = false)
abstract class GradeMixin implements SmartGrade.Owner {
    @Unique private SmartGrade longTracks$profile;

    public SmartGrade longTracks$grade() { return longTracks$profile; }

    public void longTracks$enable(int version, GradeSettings settings) {
        longTracks$profile = SmartGrade.plan((BezierConnection)(Object)this,version,settings);
    }

    @Inject(method = {"secondary", "clone()Lcom/simibubi/create/content/trains/track/BezierConnection;"}, at = @At("RETURN"))
    private void longTracks$copy(CallbackInfoReturnable<BezierConnection> result) {
        if (longTracks$profile != null) ((SmartGrade.Owner)result.getReturnValue()).longTracks$enable(longTracks$profile.version,longTracks$profile.settings);
    }

    // Railways can return early from write. Mark the root tag at allocation.
    @ModifyExpressionValue(method = "write(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/nbt/CompoundTag;",
            at = @At(value = "NEW", target = "net/minecraft/nbt/CompoundTag", ordinal = 0))
    private CompoundTag longTracks$save(CompoundTag tag) {
        if (longTracks$profile != null) {
            if(longTracks$profile.version>=3) tag.putInt("LongTracksGradeV"+longTracks$profile.version,longTracks$profile.settings.pack());
            else tag.putBoolean("LongTracksGradeV"+longTracks$profile.version,true);
        }
        return tag;
    }

    @Inject(method = "<init>(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/BlockPos;)V", at = @At("RETURN"))
    private void longTracks$load(CompoundTag tag, BlockPos origin, CallbackInfo ci) {
        if (tag.contains("LongTracksGradeV4")) longTracks$enable(4,GradeSettings.unpack(tag.getInt("LongTracksGradeV4")));
        else if (tag.contains("LongTracksGradeV3")) longTracks$enable(3,GradeSettings.unpack(tag.getInt("LongTracksGradeV3")));
        else if (tag.getBoolean("LongTracksGradeV2")) longTracks$enable(2,GradeSettings.DEFAULT);
        else if (tag.getBoolean("LongTracksGradeV1")) longTracks$enable(1,GradeSettings.DEFAULT);
    }

    @Inject(method = "write(Lnet/minecraft/network/FriendlyByteBuf;)V", at = @At("RETURN"))
    private void longTracks$send(FriendlyByteBuf buffer, CallbackInfo ci) {
        buffer.writeByte(longTracks$profile == null ? 0 : longTracks$profile.version);
        if(longTracks$profile!=null && longTracks$profile.version>=3)buffer.writeInt(longTracks$profile.settings.pack());
    }

    @Inject(method = "<init>(Lnet/minecraft/network/FriendlyByteBuf;)V", at = @At("RETURN"))
    private void longTracks$receive(FriendlyByteBuf buffer, CallbackInfo ci) {
        int version=buffer.readUnsignedByte();
        longTracks$enable(version,version>=3?GradeSettings.unpack(buffer.readInt()):GradeSettings.DEFAULT);
    }

    @Inject(method = "resolve", at = @At("RETURN"))
    private void longTracks$runtime(CallbackInfoReturnable<?> result) {
        if (longTracks$profile != null)
            ((SmartGrade.Metrics)result.getReturnValue()).longTracks$apply(longTracks$profile);
    }

    @WrapOperation(method = {"getPosition", "rasterise"}, at = @At(value = "INVOKE",
            target = "Lnet/createmod/catnip/math/VecHelper;bezier(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;F)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 longTracks$bezier(Vec3 a, Vec3 b, Vec3 p, Vec3 q, float t,
            Operation<Vec3> original) {
        SmartGrade profile = longTracks$profile;
        return profile == null ? original.call(a,b,p,q,t) : profile.sample(a,b,t,false);
    }

    @WrapOperation(method = {"getNormal", "incrementT", "rasterise"}, at = @At(value = "INVOKE",
            target = "Lnet/createmod/catnip/math/VecHelper;bezierDerivative(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;F)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 longTracks$bezierDerivative(Vec3 a, Vec3 b, Vec3 p, Vec3 q, float t,
            Operation<Vec3> original) {
        SmartGrade profile = longTracks$profile;
        return profile == null ? original.call(a,b,p,q,t) : profile.sample(a,b,t,true);
    }
}
