package su.tactics.tsuunifiedfluids.mixin.compat.mi;

import net.minecraft.core.DefaultedRegistry;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import su.tactics.tsuunifiedfluids.core.Unifier;

/**
 * MI generators (steam turbines, large steam turbine, …) key their accepted fuels by the MI id
 * ({@code MIFluids.STEAM.getId()}) and look up {@code registry.getKey(fluid)}, which is now the canonical id.
 * Store the canonical id instead.
 */
@Mixin(targets = "aztech.modern_industrialization.machines.components.FluidItemConsumerComponent$EuProductionMapBuilder", remap = false)
public abstract class EuProductionMapBuilderMixin {
    @Shadow
    @Final
    private DefaultedRegistry<?> registryAccess;

    @ModifyVariable(method = "add", at = @At("HEAD"), argsOnly = true)
    private ResourceLocation tsuunifiedfluids$canonicalId(ResourceLocation id) {
        return Unifier.canonicalId(registryAccess, id);
    }
}
