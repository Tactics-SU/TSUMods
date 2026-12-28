package dk.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

final class LootPlacement {
    static boolean apply(ServerPlayer player, BlockPos support, LootCell cell) {
        var data = LootVault.get(player).read(cell.loot);
        if (data.isEmpty()) return false;
        if (cell.creativeOnly && !restoreContainer(player, support, data)) return false;

        // Сбой одной сущности не должен мешать установке остальных на той же опоре.
        boolean ok = true;
        if (data.contains("carts") && LootCapture.lootr() && player.isCreative())
            ok = LootrCarts.restore(player, support, data, cell.turns, cell.mirrored);
        if (data.contains("frames"))
            ok &= LootFrames.restore(player, support, data.getList("frames", Tag.TAG_COMPOUND),
                    cell.turns, cell.mirrored, cell.frameCounts());
        return ok;
    }

    private static boolean restoreContainer(ServerPlayer player, BlockPos support, CompoundTag data) {
        if (!player.isCreative()) return false;
        var entity = player.serverLevel().getBlockEntity(support);
        if (LootCapture.lootr() && LootrBridge.special(entity))
            return LootrBridge.restore(player, entity, data);
        // Данные Lootr нельзя раскрывать через общий инвентарь обычного сундука.
        return !data.getBoolean("lootr") && VanillaChests.restore(player, entity, data);
    }
}
