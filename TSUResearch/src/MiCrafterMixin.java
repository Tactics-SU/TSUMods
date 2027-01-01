package su.tactics.research.mixin;

import aztech.modern_industrialization.machines.recipe.condition.MachineProcessCondition;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.google.common.collect.Iterables;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.research.Gate;

@Pseudo
@Mixin(targets="aztech.modern_industrialization.machines.components.CrafterComponent",remap=false)
abstract class MiCrafterMixin {
    @Shadow @Final private MachineProcessCondition.Context conditionContext;

    // Filter the local candidates, including MI's single previously active recipe.
    // Do not change the shared MachineRecipeType cache or interrupt paid operations.
    @ModifyReturnValue(method="getRecipes()Ljava/lang/Iterable;",at=@At("RETURN"))
    private Iterable<RecipeHolder<?>> tsu$candidates(Iterable<RecipeHolder<?>> recipes) {
        var machine = conditionContext.getBlockEntity();
        // MI serializes only its components, not BlockEntity's NeoForgeData.
        return Iterables.filter(recipes, r -> Gate.machine(machine,machine.placedBy.placerId,r.id()));
    }

    @Inject(method="lockRecipe",at=@At("HEAD"),cancellable=true)
    private void tsu$select(ResourceLocation recipe, Inventory inventory, CallbackInfo ci) {
        var machine = conditionContext.getBlockEntity();
        if (!Gate.machine(machine,machine.placedBy.placerId,recipe)) ci.cancel();
    }
}
