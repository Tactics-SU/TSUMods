package su.tactics.tsufixes.mixin.exmi;

import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Extra Mod Integrations: PneumaticCraft 1.0.3 returns empty getInputs()/getOutputs() for Refinery recipes, so
 * EMI never lists them under "uses" of crude oil or "recipes" of diesel/kerosene/gasoline/LPG.
 */
@Pseudo
@Mixin(targets = "com.kneelawk.exmi.pneumaticcraft.recipe.RefineryEmiRecipe", remap = false)
public abstract class RefineryEmiRecipeMixin {
    @Shadow
    @Final
    private EmiIngredient input;

    @Shadow
    @Final
    private List<EmiStack> outputs;

    @Inject(method = "getInputs", at = @At("HEAD"), cancellable = true, require = 0)
    private void tsufixes$inputs(CallbackInfoReturnable<List<EmiIngredient>> cir) {
        cir.setReturnValue(List.of(input));
    }

    @Inject(method = "getOutputs", at = @At("HEAD"), cancellable = true, require = 0)
    private void tsufixes$outputs(CallbackInfoReturnable<List<EmiStack>> cir) {
        cir.setReturnValue(outputs);
    }
}
