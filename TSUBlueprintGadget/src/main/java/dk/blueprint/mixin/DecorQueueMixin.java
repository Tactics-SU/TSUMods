package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.common.events.ServerBuildList;
import com.direwolf20.buildinggadgets2.common.events.ServerTickHandler;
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

@Mixin(value = ServerTickHandler.class, remap = false)
abstract class DecorQueueMixin {
    @WrapOperation(method = {"build", "exchange"}, at = @At(value = "INVOKE",
            target = "Lcom/direwolf20/buildinggadgets2/util/BuildingUtils;removeStacksFromInventory(Lnet/minecraft/world/entity/player/Player;Ljava/util/List;ZLnet/minecraft/core/GlobalPos;Lnet/minecraft/core/Direction;)Z"))
    private static boolean blueprint$refill(Player player, List<ItemStack> cost, boolean simulate,
            net.minecraft.core.GlobalPos bound, net.minecraft.core.Direction side, Operation<Boolean> original,
            @Local(argsOnly = true) ServerBuildList job) {
        boolean ok = original.call(player, cost, simulate, bound, side);
        if (!ok && simulate && dk.blueprint.LargePaste.refill(job, player, cost))
            ok = original.call(player, cost, true, bound, side);
        if (ok && !simulate) dk.blueprint.LargePaste.paid(job, cost);
        return ok;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = {"build", "exchange"}, cancellable = true,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;canSurvive(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"))
    private static void blueprint$checkPair(ServerBuildList job, Player player,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci,
            @Local(index = 7) BlockPos pos, @Local(index = 8) BlockState state,
            @Local com.direwolf20.buildinggadgets2.util.datatypes.StatePos cell) {
        if (dk.blueprint.PastePayments.occupied(job, pos, state)) {
            ci.cancel();
            return;
        }
        if (cell instanceof dk.blueprint.FillCell marker && marker.occupied
                && dk.blueprint.FillCell.keepAt(marker, job.level, pos)) {
            ci.cancel();
            return;
        }
        if (DecorPlacement.waitForSupport(job, pos, cell)) {
            ci.cancel();
            return;
        }
        if (dk.blueprint.PairedBlocks.primary(state) && DecorPlacement.plannedPair(job, pos)
                && !dk.blueprint.PairedBlocks.free(job.level, player, pos, state)) {
            ci.cancel();
        }
    }

    @WrapOperation(method = {"build", "exchange"}, at = @At(value = "INVOKE",
            target = "Lcom/direwolf20/buildinggadgets2/common/blockentities/RenderBlockBE;setRenderData(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;B)V"))
    private static void blueprint$pair(com.direwolf20.buildinggadgets2.common.blockentities.RenderBlockBE render,
            BlockState from, BlockState to, byte animation, Operation<Void> original,
            @Local(argsOnly = true) ServerBuildList job) {
        if (dk.blueprint.PairedBlocks.primary(to) && DecorPlacement.plannedPair(job, render.getBlockPos()))
            dk.blueprint.PairedBlocks.place(job.level, render.getBlockPos(), to);
        else original.call(render, from, to, animation);
        dk.blueprint.PastePayments.committed(job);
    }

    @WrapOperation(method = {"build", "exchange"}, at = @At(value = "INVOKE",
            target = "Lcom/direwolf20/buildinggadgets2/util/BuildingUtils;removeFluidStacksFromInventory(Lnet/minecraft/world/entity/player/Player;Lnet/neoforged/neoforge/fluids/FluidStack;ZLnet/minecraft/core/GlobalPos;Lnet/minecraft/core/Direction;)Z"))
    private static boolean blueprint$water(Player player, net.neoforged.neoforge.fluids.FluidStack fluid,
            boolean simulate, net.minecraft.core.GlobalPos bound, net.minecraft.core.Direction side,
            Operation<Boolean> original, @Local(argsOnly = true) ServerBuildList job) {
        return original.call(player, fluid, simulate, bound, side)
                || dk.blueprint.MeSupply.water(player, job.gadget, fluid, simulate);
    }

    @WrapOperation(
            method = {"build", "exchange"},
            at = @At(value = "INVOKE",
                    target = "Lcom/direwolf20/buildinggadgets2/util/GadgetUtils;getDropsForBlockState(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/player/Player;)Ljava/util/List;"))
    private static List<ItemStack> queueCost(ServerLevel level, BlockPos pos, BlockState state,
            Player player, Operation<List<ItemStack>> original,
            @Local(argsOnly = true) ServerBuildList job) {
        var base = original.call(level, pos, state, player);
        return DecorPlacement.price(base, job, pos, state);
    }
}
