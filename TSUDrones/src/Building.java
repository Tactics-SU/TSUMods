package su.tactics.drones;

import java.util.Set;
import dev.ftb.mods.ftbchunks.api.*;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import su.tactics.drones.api.DroneOrders.Cell;

final class Building {
    // All accepted variants cost exactly one plain item and have no block entity or inventory.
    private static final Set<Block> SIMPLE = Set.of(Blocks.STONE, Blocks.COBBLESTONE, Blocks.GLASS,
        Blocks.STONE_BRICKS, Blocks.BRICKS, Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE, Blocks.DIRT,
        Blocks.IRON_BLOCK, Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.BIRCH_PLANKS,
        Blocks.OAK_LOG, Blocks.SPRUCE_LOG, Blocks.BIRCH_LOG, Blocks.STRIPPED_OAK_LOG,
        Blocks.POLISHED_BASALT, Blocks.QUARTZ_PILLAR, Blocks.HAY_BLOCK);
    static boolean supported(BlockState s) {
        return SIMPLE.contains(s.getBlock()) || ((s.is(Blocks.OAK_STAIRS) || s.is(Blocks.STONE_BRICK_STAIRS))
            && s.getFluidState().isEmpty());
    }
    static boolean plain(ItemStack stack, Item item) {
        return stack.is(item) && stack.getComponentsPatch().isEmpty();
    }
    private static final class Claims {
        static boolean allowed(ServerPlayer p, BlockPos pos) {
            var api=FTBChunksAPI.api();
            return api.isManagerLoaded() && !api.getManager().shouldPreventInteraction(
                p,InteractionHand.MAIN_HAND,pos,Protection.EDIT_BLOCK,null);
        }
    }
    static boolean allowed(ServerPlayer p, BlockPos pos) {
        ServerLevel l=p.serverLevel();
        return p.isAlive() && !p.isSpectator() && p.mayBuild() && l.mayInteract(p,pos)
            && l.getWorldBorder().isWithinBounds(pos)
            && (!ModList.get().isLoaded("ftbchunks") || Claims.allowed(p,pos));
    }
    static boolean loaded(ServerLevel l, BlockPos pos) {
        // Shape updates and placement events also inspect neighbours.
        return l.hasChunksAt(pos.offset(-1,0,-1),pos.offset(1,0,1));
    }
    static String place(ServerPlayer p, Cell c, int slot) {
        var level=p.serverLevel();
        var pos=c.pos();
        var state=c.state();
        if (!loaded(level,pos)) return "Чанк выгружен";
        if (level.getBlockState(pos)==state) return null;
        if (!supported(state) || !level.getBlockState(pos).isAir()) return "Препятствие";
        if (!allowed(p,pos)) return "Нет прав";
        if (!state.canSurvive(level,pos) || !level.isUnobstructed(state,pos,CollisionContext.empty())
                || Block.updateFromNeighbourShapes(state,level,pos)!=state) return "Мешает окружение";
        ItemStack material=p.getInventory().getItem(slot);
        if (!plain(material,state.getBlock().asItem())) return "Резерв изменён";

        // Tentative write: no drops, no client or neighbour update before listeners approve.
        var before=BlockSnapshot.create(level.dimension(),level,pos);
        if (!level.setBlock(pos,state,Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS))
            return "Отказ мира";
        boolean committed=false;
        try {
            if (EventHooks.onBlockPlace(p,before,Direction.UP)) return "Установка запрещена";
            if (level.getBlockState(pos)!=state || p.getInventory().getItem(slot)!=material
                    || !plain(material,state.getBlock().asItem())) return "Мир или резерв изменён";
            material.shrink(1);
            committed=true;
        } finally {
            if (!committed && level.getBlockState(pos)==state) before.restore();
        }
        p.getInventory().setChanged();
        level.sendBlockUpdated(pos,before.getState(),state,Block.UPDATE_ALL);
        level.updateNeighborsAt(pos,state.getBlock());
        state.updateNeighbourShapes(level,pos,Block.UPDATE_ALL);
        return null;
    }
}
