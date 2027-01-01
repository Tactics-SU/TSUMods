package su.tactics.tsuunifiedfluids.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.registries.GameData;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsuunifiedfluids.core.Unifier;

/**
 * Hooks the registration loop: aliases for a registry are installed as soon as every mod has handled its
 * RegisterEvent, so the canonical entries exist and DeferredHolders of merged entries can bind lazily.
 */
@Mixin(value = GameData.class, remap = false)
public abstract class GameDataMixin {
    @WrapOperation(method = "postRegisterEvents",
            at = @At(value = "INVOKE", target = "Lnet/neoforged/fml/ModLoader;postEventWrapContainerInModOrder(Lnet/neoforged/bus/api/Event;)V"))
    private static void tsuunifiedfluids$afterEachRegistry(Event event, Operation<Void> original) {
        original.call(event);
        if (event instanceof RegisterEvent re) {
            Unifier.get().afterRegistry(re.getRegistryKey().location());
        }
    }

    @Inject(method = "postRegisterEvents",
            at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/common/CommonHooks;modifyAttributes()V"))
    private static void tsuunifiedfluids$afterAllRegistries(CallbackInfo ci) {
        Unifier.get().finish();
    }
}
