package su.tactics.research.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.research.Gate;

@Mixin(CrafterBlock.class)
abstract class CrafterMixin {
    @ModifyExpressionValue(method="dispenseFrom", at=@At(value="INVOKE",
        target="Lnet/minecraft/world/level/block/CrafterBlock;getPotentialResults(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/crafting/CraftingInput;)Ljava/util/Optional;"))
    private Optional<RecipeHolder<CraftingRecipe>> tsu$onPulse(Optional<RecipeHolder<CraftingRecipe>> result,
            BlockState state, ServerLevel level, BlockPos pos) {
        if (result.isPresent() && !Gate.machine(level.getBlockEntity(pos), null, result.get().id())) return Optional.empty();
        return result;
    }
}
