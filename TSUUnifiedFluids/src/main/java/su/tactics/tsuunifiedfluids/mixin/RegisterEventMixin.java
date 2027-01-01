package su.tactics.tsuunifiedfluids.mixin;

import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.Registry;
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
 * Drops registrations of merged entries. Both overloads are covered: DeferredRegister uses the supplier one,
 * Registrate and others the helper one. The supplier is never called, so the merged object is never created.
 */
@Mixin(value = RegisterEvent.class, remap = false)
public abstract class RegisterEventMixin {
    @Shadow
    @Final
    private ResourceKey<? extends Registry<?>> registryKey;

    @Shadow
    @Final
    private Registry<?> registry;

    @Inject(method = "register(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/resources/ResourceLocation;Ljava/util/function/Supplier;)V",
            at = @At("HEAD"), cancellable = true)
    private <T> void tsuunifiedfluids$skipSupplier(ResourceKey<? extends Registry<T>> key, ResourceLocation name, Supplier<T> supplier, CallbackInfo ci) {
        if (this.registryKey.equals(key) && Unifier.get().shouldSuppress(key.location(), name)) {
            ci.cancel();
        }
    }

    @Inject(method = "register(Lnet/minecraft/resources/ResourceKey;Ljava/util/function/Consumer;)V",
            at = @At("HEAD"), cancellable = true)
    @SuppressWarnings("unchecked")
    private <T> void tsuunifiedfluids$filterHelper(ResourceKey<? extends Registry<T>> key, Consumer<RegisterEvent.RegisterHelper<T>> consumer, CallbackInfo ci) {
        if (!this.registryKey.equals(key)) {
            return;
        }
        Unifier unifier = Unifier.get();
        ResourceLocation registryId = key.location();
        if (!unifier.hasSuppressions(registryId)) {
            return;
        }
        Registry<T> target = (Registry<T>) this.registry;
        consumer.accept((name, value) -> {
            if (!unifier.shouldSuppress(registryId, name)) {
                Registry.register(target, name, value);
            }
        });
        ci.cancel();
    }
}
