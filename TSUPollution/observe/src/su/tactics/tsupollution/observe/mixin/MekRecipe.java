package su.tactics.tsupollution.observe.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import mekanism.api.energy.IEnergyContainer;
import mekanism.api.recipes.cache.CachedRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsupollution.observe.Sources;

@Mixin(value=CachedRecipe.class,remap=false)
abstract class MekRecipe {
    // Internal EXECUTE only in this pinned callback. The return is the actual debit, not the requested amount.
    @ModifyExpressionValue(method="lambda$setEnergyRequirements$8",require=1,allow=1,
            at=@At(value="INVOKE",target="Lmekanism/api/energy/IEnergyContainer;extract(JLmekanism/api/Action;Lmekanism/api/AutomationType;)J"))
    private static long tsup$process(long actual,IEnergyContainer container,long requested) {
        if(actual>0 && container instanceof MekOwner owner)Sources.joules(owner.tsup$tile(),actual);
        return actual;
    }
}
