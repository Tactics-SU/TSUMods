package su.tactics.tsupollution.observe.mixin;

import aztech.modern_industrialization.machines.recipe.condition.MachineProcessCondition;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.swedz.tesseract.neoforge.compat.mi.component.craft.AbstractModularCrafterComponent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsupollution.observe.Sources;

@Mixin(value=AbstractModularCrafterComponent.class,remap=false)
abstract class EiRecipe {
    @Shadow @Final protected MachineProcessCondition.Context conditionContext;
    @Shadow protected Object activeRecipe;
    // Tesseract 1.12.21: aggregate debit at the controller, before the separate overdrive branch.
    @ModifyExpressionValue(method="tickRecipe",require=1,allow=1,at=@At(value="INVOKE",ordinal=0,
            target="Lnet/swedz/tesseract/neoforge/compat/mi/component/craft/ModularCrafterAccessBehavior;consumeEu(JLaztech/modern_industrialization/util/Simulation;)J"))
    private long tsup$process(long actual) {
        if(actual>0)Sources.eu(conditionContext.getBlockEntity(),actual,activeRecipe);
        return actual;
    }
}
