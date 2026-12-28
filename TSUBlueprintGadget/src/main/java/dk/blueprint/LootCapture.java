package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;

import java.util.Map;

public final class LootCapture {
    static boolean lootr() {
        return ModList.get().isLoaded("lootr");
    }

    public static void capture(ItemActionContext context, ItemStack stack) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        var level = player.serverLevel();
        var cells = BG2Data.get(player.server.overworld()).getCopyPasteList(GadgetNBT.getUUID(stack), false);
        if (cells == null || cells.isEmpty()) return;
        var origin = GadgetNBT.getCopyStartPos(stack);
        var bounds = AABB.encapsulatingFullBlocks(origin.offset(cells.getFirst().pos),
                origin.offset(cells.getLast().pos));
        boolean enabled = lootr();
        var carts = enabled && player.isCreative() ? LootrCarts.capture(player, bounds)
                : Map.<BlockPos, ListTag>of();
        var frames = LootFrames.capture(player, bounds, enabled);
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            var pos = origin.offset(cell.pos);
            var captured = captureCell(player, cell, pos, frames.get(pos), carts.get(pos), enabled);
            if (captured != cell) cells.set(i, captured);
        }
    }

    private static StatePos captureCell(ServerPlayer player, StatePos cell, BlockPos pos,
                                        ListTag frames, ListTag carts, boolean enabled) {
        boolean attached = frames != null || carts != null;
        // BG2 может заменить блок с данными воздухом. Для таких ячеек сверяемся с миром.
        if (!attached && !cell.state.hasBlockEntity() && !cell.state.isAir()) return cell;
        var level = player.serverLevel();
        var actual = level.getBlockState(pos);
        if (!attached && !actual.hasBlockEntity()) return cell;

        var entity = actual.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        var data = new CompoundTag();
        boolean creativeOnly = false;
        if (enabled && LootrBridge.special(entity)) {
            if (!player.isCreative()) return skipped(cell);
            creativeOnly = true;
            cell = new StatePos(LootrBridge.initialState(actual), cell.pos);
            LootrBridge.capture(player, entity, data);
        } else if (actual.getBlock() instanceof ChestBlock && entity instanceof ChestBlockEntity chest
                && VanillaChests.filled(player, pos, actual, chest)) {
            if (!player.isCreative()) return skipped(cell);
            creativeOnly = true;
            cell = new StatePos(actual, cell.pos);
            VanillaChests.capture(player, chest, data);
        }

        if (cell.state.isAir() || (!creativeOnly && !attached)) return cell;
        if (carts != null) data.put("carts", carts);
        if (frames != null) data.put("frames", frames);
        return LootCell.captured(cell, LootVault.get(player).store(data), creativeOnly, frames);
    }

    // Метка отличает пропуск от воздуха, который в режиме замены очищает место.
    private static LootCell skipped(StatePos cell) {
        return LootCell.mark(new StatePos(Blocks.AIR.defaultBlockState(), cell.pos), null, true, 0);
    }
}
