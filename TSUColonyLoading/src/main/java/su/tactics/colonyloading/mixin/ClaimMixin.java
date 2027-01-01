package su.tactics.colonyloading.mixin;

import com.minecolonies.api.colony.claim.ChunkClaimData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.colonyloading.Loading;

@Mixin(value = ChunkClaimData.class, remap = false)
public abstract class ClaimMixin {
    @Inject(method = {"addColony", "removeColony", "reset", "setOwningColony", "removeBuildingClaim", "addBuildingClaim", "setStaticColonyClaim"}, at = @At("RETURN"))
    private void tsucl$changed(CallbackInfo ci) {
        Loading.dirty();
    }
}
