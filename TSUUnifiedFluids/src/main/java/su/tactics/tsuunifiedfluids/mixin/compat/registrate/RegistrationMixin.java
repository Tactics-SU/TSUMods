package su.tactics.tsuunifiedfluids.mixin.compat.registrate;

import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsuunifiedfluids.core.Unifier;

/**
 * Registrate builds the object <em>before</em> calling {@link RegisterEvent#register}, so filtering there is too
 * late: a merged liquid block would be constructed with the aliased (foreign) fluid and fail its cast. Skip the
 * whole registration, including the entry's register callbacks.
 * <p>
 * Registrate is shaded/jar-in-jar under its own package by every mod that uses it; when absent, this mixin has
 * no target and does nothing.
 */
@Mixin(targets = "com.tterrag.registrate.AbstractRegistrate$Registration", remap = false)
public abstract class RegistrationMixin {
    @Shadow
    @Final
    private ResourceLocation name;

    @Shadow
    @Final
    private ResourceKey<?> type;

    @Inject(method = "register(Lnet/neoforged/neoforge/registries/RegisterEvent;)V", at = @At("HEAD"), cancellable = true)
    private void tsuunifiedfluids$skip(RegisterEvent event, CallbackInfo ci) {
        if (Unifier.get().shouldSuppress(type.location(), name)) {
            ci.cancel();
        }
    }
}
