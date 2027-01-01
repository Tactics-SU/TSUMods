package su.tactics.tsuwrench;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

final class Delivery {
    static boolean give(ServerPlayer player, ServerLevel level, BlockPos pos, ItemStack one) {
        if (one.isEmpty() || one.getCount() != 1) throw new IllegalStateException("Expected exactly one packed block");
        if (insertOne(player.getInventory(), one)) {
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.5F, 1.0F);
            return true;
        }
        // A machine drop, not a player toss. No creative deletion and no ITEM_PICKUP on fallback.
        // Use the player's feet so the removed block does not have to leave a safe air space.
        var drop = new ItemEntity(level, player.getX(), player.getY() + 0.25, player.getZ(), one.copy());
        drop.getPersistentData().putBoolean(FallbackDrop.MARKER, true);
        drop.setDefaultPickUpDelay();
        if (level.addFreshEntity(drop)) return true;
        TsuWrench.LOG.error("Packed NC drop rejected at {} in {}; no retry. Recovery stack: {}",
                pos, level.dimension().location(), one.save(level.registryAccess()));
        return false;
    }

    static boolean insertOne(Inventory inventory, ItemStack one) {
        if (one.isEmpty() || one.getCount() != 1) return false;
        // Inventory.add() without a slot consumes leftovers in creative, reporting success on a full inventory.
        int merge = inventory.getSlotWithRemainingSpace(one);
        if (merge >= 0) {
            var existing = inventory.getItem(merge);
            existing.grow(1);
            existing.setPopTime(5);
        } else {
            int free = inventory.getFreeSlot();
            if (free < 0) return false;
            var placed = one.copy();
            placed.setPopTime(5);
            inventory.setItem(free, placed);
        }
        inventory.setChanged();
        return true;
    }

    private Delivery() {}
}
