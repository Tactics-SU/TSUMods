package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dk.blueprint.GadgetMode;
import dk.blueprint.RailPlan;
import dk.blueprint.Rails;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BuildingUtils.class, remap = false)
abstract class RailBuildMixin {
    @WrapOperation(method = {"build", "exchange"}, at = @At(value = "NEW",
            target = "com/direwolf20/buildinggadgets2/util/FakeRenderingWorld"))
    private static com.direwolf20.buildinggadgets2.util.FakeRenderingWorld blueprint$sharedWorld(
            Level level, ArrayList<StatePos> cells, BlockPos origin,
            Operation<com.direwolf20.buildinggadgets2.util.FakeRenderingWorld> original,
            @Local(argsOnly = true) ItemStack tool) {
        var world = dk.blueprint.LargePaste.world(tool);
        return world == null ? original.call(level, cells, origin) : world;
    }

    @WrapOperation(method = {"build", "exchange"}, at = @At(value = "INVOKE",
            target = "Lcom/direwolf20/buildinggadgets2/util/BuildingUtils;removeStacksFromInventory(Lnet/minecraft/world/entity/player/Player;Ljava/util/List;ZLnet/minecraft/core/GlobalPos;Lnet/minecraft/core/Direction;)Z"))
    private static boolean blueprint$stock(Player player, java.util.List<ItemStack> items, boolean simulate,
            net.minecraft.core.GlobalPos bound, net.minecraft.core.Direction side, Operation<Boolean> original,
            @Local(argsOnly = true) ItemStack tool) {
        if (simulate && dk.blueprint.LargePaste.planning(tool))
            return dk.blueprint.LargePaste.stock(items, () -> original.call(player, items, true, bound, side));
        return original.call(player, items, simulate, bound, side);
    }

    // FakeRenderingWorld должен видеть обе половины, но оплачивается только одна.
    @WrapOperation(method = {"build", "exchange"}, at = @At(value = "INVOKE",
            target = "Ljava/util/ArrayList;iterator()Ljava/util/Iterator;"))
    private static java.util.Iterator<StatePos> blueprint$singleItem(ArrayList<StatePos> cells,
            Operation<java.util.Iterator<StatePos>> original, @Local(argsOnly = true) ItemStack tool) {
        if (tool != null && GadgetMode.BLUEPRINTS.matches(tool)
                && cells.stream().anyMatch(c -> dk.blueprint.PairedBlocks.secondary(c.state)))
            return cells.stream().filter(c -> !dk.blueprint.PairedBlocks.secondary(c.state)).iterator();
        return original.call(cells);
    }

    @WrapOperation(method = {"build", "exchange"}, at = @At(value = "INVOKE",
            target = "Lcom/direwolf20/buildinggadgets2/util/BuildingUtils;removeFluidStacksFromInventory(Lnet/minecraft/world/entity/player/Player;Lnet/neoforged/neoforge/fluids/FluidStack;ZLnet/minecraft/core/GlobalPos;Lnet/minecraft/core/Direction;)Z"))
    private static boolean blueprint$water(Player player, net.neoforged.neoforge.fluids.FluidStack fluid,
            boolean simulate, net.minecraft.core.GlobalPos bound, net.minecraft.core.Direction side,
            Operation<Boolean> original, @Local(argsOnly = true) ItemStack tool,
            @com.llamalad7.mixinextras.sugar.Share("waterNotice")
            com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef warned) {
        if (original.call(player, fluid, simulate, bound, side)
                || dk.blueprint.MeSupply.water(player, tool, fluid, simulate)) return true;
        if (!warned.get() && tool != null && GadgetMode.BLUEPRINTS.matches(tool)
                && fluid.getFluid() == net.minecraft.world.level.material.Fluids.WATER) {
            warned.set(true);
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("bp.noWater"), true);
        }
        return false;
    }

    // BG2 rejects non-source fluids during exchange. Validate vanilla water with
    // the same deny list and hardness rules as a source. The queue still sees the
    // real flow, so it cannot return a bucket of water for a non-source block.
    @WrapOperation(method = "exchange", at = @At(value = "INVOKE",
            target = "Lcom/direwolf20/buildinggadgets2/util/GadgetUtils;isValidBlockState(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"))
    private static boolean blueprint$flowingWater(BlockState current, Level level, BlockPos pos,
            Operation<Boolean> original, @Local(argsOnly = true) ItemStack tool,
            @Local(index = 13) StatePos cell) {
        if (current.is(Blocks.WATER) && !current.getFluidState().isSource()
                && !cell.state.isAir() && (cell.state.getFluidState().isEmpty()
                        || cell.state == Blocks.WATER.defaultBlockState())
                && tool != null && GadgetMode.BLUEPRINTS.matches(tool))
            return original.call(Blocks.WATER.defaultBlockState(), level, pos);
        return original.call(current, level, pos);
    }

    @Inject(method = "build", at = @At("HEAD"), cancellable = true)
    private static void supplyBuild(Level level, Player player, ArrayList<StatePos> cells,
            BlockPos origin, ItemStack tool, boolean items, CallbackInfoReturnable<UUID> ci,
            @Share("pasteEnergy") LocalIntRef energy) {
        if (items && !dk.blueprint.LargePaste.planning(tool) && GadgetMode.BLUEPRINTS.matches(tool))
            energy.set(BuildingUtils.getEnergyStored(tool));
        if (RailPlan.blocked(cells)) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("bp.railVersion"), false);
            ci.setReturnValue(UUID.randomUUID());
            return;
        }
        if (items && !dk.blueprint.LargePaste.planning(tool)) dk.blueprint.MeSupply.beforePlacement(player, tool, cells, origin, false, false);
    }

    @Inject(method = "exchange", at = @At("HEAD"), cancellable = true)
    private static void supplyExchange(Level level, Player player, ArrayList<StatePos> cells,
            BlockPos origin, ItemStack tool, boolean items, boolean exchanger, CallbackInfoReturnable<UUID> ci,
            @Share("pasteEnergy") LocalIntRef energy) {
        if (items && !dk.blueprint.LargePaste.planning(tool) && GadgetMode.BLUEPRINTS.matches(tool))
            energy.set(BuildingUtils.getEnergyStored(tool));
        if (RailPlan.blocked(cells)) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("bp.railVersion"), false);
            ci.setReturnValue(UUID.randomUUID());
            return;
        }
        if (items && !dk.blueprint.LargePaste.planning(tool)) dk.blueprint.MeSupply.beforePlacement(player, tool, cells, origin, true, exchanger);
    }

    @Inject(method = "build", at = @At("RETURN"))
    private static void buildRails(Level level, Player player, ArrayList<StatePos> cells,
            BlockPos origin, ItemStack tool, boolean items, CallbackInfoReturnable<UUID> ci,
            @Share("pasteEnergy") LocalIntRef energy) {
        if (dk.blueprint.LargePaste.planning(tool)) return;
        if (items && GadgetMode.BLUEPRINTS.matches(tool))
            dk.blueprint.PastePayments.register(player, tool, ci.getReturnValue(),
                    energy.get() - BuildingUtils.getEnergyStored(tool));
        dk.blueprint.DecorPlacement.enqueue(player, tool, cells, ci.getReturnValue());
        if (cells instanceof RailPlan plan)
            Rails.schedule(player, tool, plan, origin, ci.getReturnValue());
    }

    @Inject(method = "exchange", at = @At("RETURN"))
    private static void exchangeRails(Level level, Player player, ArrayList<StatePos> cells,
            BlockPos origin, ItemStack tool, boolean items, boolean undo, CallbackInfoReturnable<UUID> ci,
            @Share("pasteEnergy") LocalIntRef energy) {
        if (dk.blueprint.LargePaste.planning(tool)) return;
        if (items && GadgetMode.BLUEPRINTS.matches(tool))
            dk.blueprint.PastePayments.register(player, tool, ci.getReturnValue(),
                    energy.get() - BuildingUtils.getEnergyStored(tool));
        dk.blueprint.DecorPlacement.enqueue(player, tool, cells, ci.getReturnValue());
        if (cells instanceof RailPlan plan)
            Rails.schedule(player, tool, plan, origin, ci.getReturnValue());
    }
}
