package su.tactics.tsupollution.observe.mixin;

import aztech.modern_industrialization.machines.components.CrafterComponent;
import aztech.modern_industrialization.machines.recipe.condition.MachineProcessCondition;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsupollution.observe.Sources;

@Mixin(value=CrafterComponent.class,remap=false)
abstract class MiRecipe {
    @Shadow @Final private MachineProcessCondition.Context conditionContext;
    @Shadow private net.minecraft.world.item.crafting.RecipeHolder<?> activeRecipe;
    // 2.5.13: SIMULATE, recipe ACT, overdrive ACT. Never bill idle overdrive.
    @ModifyExpressionValue(method="tickRecipe",require=1,allow=1,at=@At(value="INVOKE",ordinal=1,
            target="Laztech/modern_industrialization/machines/components/CrafterComponent$Behavior;consumeEu(JLaztech/modern_industrialization/util/Simulation;)J"))
    private long tsup$process(long actual) {
        if(actual>0)Sources.eu(conditionContext.getBlockEntity(),actual,activeRecipe);
        return actual;
    }
}
