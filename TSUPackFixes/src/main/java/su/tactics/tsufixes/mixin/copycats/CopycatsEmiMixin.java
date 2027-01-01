package su.tactics.tsufixes.mixin.copycats;

import dev.emi.emi.api.EmiInitRegistry;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsufixes.client.CopycatsIndex;

@Pseudo
@Mixin(targets = "com.copycatsplus.copycats.compat.recipe_viewers.CopycatsEMI", remap = false)
public abstract class CopycatsEmiMixin implements EmiPlugin {
    // The gated plugin inherits EMI's empty default. Capture before EMI builds creative groups.
    @Override public void initialize(EmiInitRegistry registry) {
        CopycatsIndex.begin();
    }

    @Inject(method = "register(Ldev/emi/emi/api/EmiRegistry;)V", at = @At("RETURN"), require = 1)
    private void tsu$filter(EmiRegistry registry, CallbackInfo ci) {
        CopycatsIndex.register(registry);
    }

    @Inject(method = "refreshItemList()V", at = @At("HEAD"), cancellable = true, require = 1)
    private static void tsu$defer(CallbackInfo ci) {
        ci.cancel();
        CopycatsIndex.changed();
    }
}
