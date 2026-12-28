package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.common.items.GadgetCopyPaste;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import dk.blueprint.Blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

import java.util.ArrayList;

@Mixin(value = GadgetCopyPaste.class, remap = false)
abstract class ExchangeMixin {
    @Inject(method = "onAction", at = @At("HEAD"), cancellable = true)
    private void blueprint$checkAxes(com.direwolf20.buildinggadgets2.util.context.ItemActionContext context,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.InteractionResultHolder<ItemStack>> ci) {
        var tool = context.stack();
        var locks = dk.blueprint.AxisLocks.read(tool);
        if (locks.mask() == 0) return;
        var hit = com.direwolf20.buildinggadgets2.common.items.BaseGadget.getHitPos(context);
        if (!locks.reachable(context.player(), tool, dk.blueprint.AxisLocks.origin(tool, hit))) {
            context.player().displayClientMessage(net.minecraft.network.chat.Component.translatable("bp.axesFar"), true);
            ci.setReturnValue(net.minecraft.world.InteractionResultHolder.fail(tool));
        }
    }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "onAction", require = 2,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;offset(Lnet/minecraft/core/Vec3i;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos blueprint$origin(BlockPos origin, com.direwolf20.buildinggadgets2.util.context.ItemActionContext context) {
        return dk.blueprint.AxisLocks.read(context.stack()).apply(origin);
    }

    // A creative template may later be handed to a survival player.
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "onAction",
            at = @At(value = "INVOKE", target = "Lcom/direwolf20/buildinggadgets2/common/worlddata/BG2Data;getCopyPasteList(Ljava/util/UUID;Z)Ljava/util/ArrayList;"))
    private ArrayList<StatePos> protectLoot(ArrayList<StatePos> cells,
            com.direwolf20.buildinggadgets2.util.context.ItemActionContext context) {
        return dk.blueprint.LootCell.forPlayer(cells, context.player());
    }

    // In normal paste air is skipped. Leaving it in FakeRenderingWorld masks existing
    // supports and causes BG2 to turn standing and wall signs into air.
    @ModifyArg(method = "onAction", at = @At(value = "INVOKE",
            target = "Lcom/direwolf20/buildinggadgets2/util/BuildingUtils;build(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Ljava/util/ArrayList;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;Z)Ljava/util/UUID;"),
            index = 2)
    private ArrayList<StatePos> blueprint$keepSupports(Level level, Player player, ArrayList<StatePos> cells,
            BlockPos origin, ItemStack tool, boolean needItems) {
        var planned = dk.blueprint.PairedBlocks.plan(cells, level, player, origin, tool);
        if (tool.getItem() instanceof Blueprint.Gadget) return withoutAir(planned);
        var visible = new ArrayList<>(planned);
        visible.removeIf(c -> c instanceof dk.blueprint.FillCell marker && marker.occupied);
        return dk.blueprint.RailPlan.inherit(planned, visible);
    }

    // Replace excavates AIR. Only VOID_AIR and legacy skip-air models suppress excavation.
    @ModifyArg(
            method = "onAction",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/direwolf20/buildinggadgets2/util/BuildingUtils;exchange(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Ljava/util/ArrayList;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;ZZ)Ljava/util/UUID;"),
            index = 2)
    private ArrayList<StatePos> skipEmpty(
            Level level,
            Player player,
            ArrayList<StatePos> cells,
            BlockPos origin,
            ItemStack tool,
            boolean needItems,
            boolean undo) {
        cells = dk.blueprint.PairedBlocks.plan(cells, level, player, origin, tool);
        if (!(tool.getItem() instanceof Blueprint.Gadget)) {
            // A paper template exported by the library can also be loaded into a BG2 gadget.
            if (cells.stream().noneMatch(c -> c instanceof dk.blueprint.FillCell
                    || c.state.is(net.minecraft.world.level.block.Blocks.VOID_AIR))) return cells;
            var visible = new ArrayList<>(cells);
            visible.removeIf(c -> c.state.is(net.minecraft.world.level.block.Blocks.VOID_AIR)
                    || dk.blueprint.FillCell.keep(c, level, origin));
            return dk.blueprint.RailPlan.inherit(cells, visible);
        }
        boolean skipAir = tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getBoolean("blueprint_skip_air");
        var placed = new ArrayList<StatePos>(cells.size());
        for (var cell : cells) {
            if (dk.blueprint.FillCell.keep(cell, level, origin)) continue;
            if (cell.state.is(net.minecraft.world.level.block.Blocks.VOID_AIR)
                    || skipAir && cell.state.isAir()) continue;
            var block = cell.state.getBlock();
            if (block instanceof WallBlock || block instanceof FenceBlock || block instanceof IronBarsBlock) {
                var pos = origin.offset(cell.pos);
                if (level.hasChunkAt(pos) && sameFence(cell.state, level.getBlockState(pos))) continue;
            }
            placed.add(cell);
        }
        return dk.blueprint.RailPlan.inherit(cells, placed);
    }

    // Ignore only connections derived from neighbours. Keep waterlogging and mod properties.
    // Filter before BG2 simulates material use and charges FE, including automatic ME supply.
    @org.spongepowered.asm.mixin.Unique
    private static boolean sameFence(BlockState desired, BlockState current) {
        if (!current.is(desired.getBlock())) return false;
        if (desired.getBlock() instanceof WallBlock)
            return desired.setValue(WallBlock.UP, current.getValue(WallBlock.UP))
                    .setValue(WallBlock.NORTH_WALL, current.getValue(WallBlock.NORTH_WALL))
                    .setValue(WallBlock.SOUTH_WALL, current.getValue(WallBlock.SOUTH_WALL))
                    .setValue(WallBlock.WEST_WALL, current.getValue(WallBlock.WEST_WALL))
                    .setValue(WallBlock.EAST_WALL, current.getValue(WallBlock.EAST_WALL)) == current;
        return desired.setValue(CrossCollisionBlock.NORTH, current.getValue(CrossCollisionBlock.NORTH))
                .setValue(CrossCollisionBlock.SOUTH, current.getValue(CrossCollisionBlock.SOUTH))
                .setValue(CrossCollisionBlock.WEST, current.getValue(CrossCollisionBlock.WEST))
                .setValue(CrossCollisionBlock.EAST, current.getValue(CrossCollisionBlock.EAST)) == current;
    }

    @org.spongepowered.asm.mixin.Unique
    private static ArrayList<StatePos> withoutAir(ArrayList<StatePos> cells) {
        var placed = new ArrayList<StatePos>();
        for (var cell : cells) if (!cell.state.isAir()
                && !(cell instanceof dk.blueprint.FillCell marker && marker.occupied)) placed.add(cell);
        return dk.blueprint.RailPlan.inherit(cells, placed);
    }
}
