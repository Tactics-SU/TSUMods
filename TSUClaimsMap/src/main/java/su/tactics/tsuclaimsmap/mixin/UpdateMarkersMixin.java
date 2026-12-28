package su.tactics.tsuclaimsmap.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;
import su.tactics.tsuclaimsmap.ClaimLayer;
import xyz.jpenilla.squaremap.api.LayerProvider;
import xyz.jpenilla.squaremap.api.marker.Marker;

/** Narrow compatibility fix for the exact squaremap 1.3.2 writer. */
@Mixin(targets = "xyz.jpenilla.squaremap.common.task.UpdateMarkers", remap = false)
abstract class UpdateMarkersMixin {
    // UpdateMarkers copies getMarkers() before hashing, so a custom collection hash would be lost.
    // Only the private comparison map receives this value; serializeLayer builds a separate map.
    @ModifyArg(method = "lambda$run$0", index = 1, require = 1, allow = 1,
        slice = @Slice(from = @At(value = "INVOKE", target = "Ljava/util/List;hashCode()I"),
            to = @At(value = "INVOKE", target = "Ljava/util/Map;equals(Ljava/lang/Object;)Z")),
        at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object tsuclaimsmap$exactMarkerCacheKey(Object hash, @Local LayerProvider provider,
                                                    @Local(ordinal = 1) List<Marker> snapshot) {
        return provider instanceof ClaimLayer ? snapshot : hash;
    }
}
