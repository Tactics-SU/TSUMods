package su.tactics.research.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.research.Gate;

@Mixin(CraftingMenu.class)
abstract class ManualMixin {
    // Shared by CraftingMenu and InventoryMenu. Let vanilla clear and sync the result.
    @WrapOperation(method="slotChangedCraftingGrid", at=@At(value="INVOKE",
        target="Lnet/minecraft/world/inventory/ResultContainer;setRecipeUsed(Lnet/minecraft/world/level/Level;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/crafting/RecipeHolder;)Z"))
    private static boolean tsu$canCraft(ResultContainer dest, Level level, ServerPlayer player,
                                        RecipeHolder<?> recipe, Operation<Boolean> original) {
        return Gate.manual(player,recipe.id()) && original.call(dest,level,player,recipe);
    }
}
