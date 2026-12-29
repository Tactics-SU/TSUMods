package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import dk.blueprint.DecorPlacement;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(value = BuildingUtils.class, remap = false)
abstract class DecorPriceMixin {
    // BG2 creates a fresh StatePos after charging FE. Carry the condition into the tick queue.
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "exchange",
            at = @At(value = "NEW", target = "com/direwolf20/buildinggadgets2/util/datatypes/StatePos"))
    private static StatePos blueprint$queuedMarker(StatePos queued, @Local(index = 13) StatePos source) {
        return source instanceof dk.blueprint.FillCell marker && marker.occupied
                ? new dk.blueprint.FillCell(queued, true) : queued;
    }

    // Same item ID can represent different finished stairs, slabs and roof tiles.
    @WrapOperation(method = {"lambda$checkInventoryForItems$1", "lambda$checkHandlerForItems$0", "countItemStacks"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;isSameItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z"))
    private static boolean blueprint$match(ItemStack a, ItemStack b, Operation<Boolean> original) {
        return original.call(a, b) && dk.blueprint.DecorCell.sameFinish(a, b);
    }

    @WrapOperation(
            method = "build",
            at = @At(value = "INVOKE",
                    target = "Lcom/direwolf20/buildinggadgets2/util/GadgetUtils;getDropsForBlockState(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/player/Player;)Ljava/util/List;"))
    private static List<ItemStack> buildCost(ServerLevel level, BlockPos pos, BlockState state,
            Player player, Operation<List<ItemStack>> original,
            @Local(argsOnly = true) ItemStack tool, @Local(index = 12) StatePos cell) {
        if (dk.blueprint.LargePaste.planning(tool))
            return dk.blueprint.LargePaste.price(cell, state, () -> original.call(level, pos, state, player));
        var base = original.call(level, pos, state, player);
        return DecorPlacement.price(base, tool, cell, state);
    }

    @WrapOperation(
            method = "exchange",
            at = @At(value = "INVOKE",
                    target = "Lcom/direwolf20/buildinggadgets2/util/GadgetUtils;getDropsForBlockState(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/player/Player;)Ljava/util/List;"))
    private static List<ItemStack> exchangeCost(ServerLevel level, BlockPos pos, BlockState state,
            Player player, Operation<List<ItemStack>> original,
            @Local(argsOnly = true) ItemStack tool, @Local(index = 13) StatePos cell) {
        if (dk.blueprint.LargePaste.planning(tool))
            return dk.blueprint.LargePaste.price(cell, state, () -> original.call(level, pos, state, player));
        var base = original.call(level, pos, state, player);
        return DecorPlacement.price(base, tool, cell, state);
    }
}
