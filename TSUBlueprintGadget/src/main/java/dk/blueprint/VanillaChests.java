package dk.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

/** Обе половины заполненного сундука доступны только в креативе.
 * В хранилище записываем содержимое каждой половины отдельно. */
final class VanillaChests {
    static boolean filled(ServerPlayer player, BlockPos pos, BlockState state, ChestBlockEntity chest) {
        if (hasLoot(chest)) return true;
        if (state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return false;
        var other = pos.relative(ChestBlock.getConnectedDirection(state));
        return player.serverLevel().getBlockEntity(other) instanceof ChestBlockEntity pair && hasLoot(pair);
    }

    // Не открываем ещё не сгенерированный лут ради копирования.
    private static boolean hasLoot(ChestBlockEntity chest) {
        return chest.getLootTable() != null || LootCapture.lootr() && LootrBridge.special(chest) || !chest.isEmpty();
    }

    static void capture(ServerPlayer player, ChestBlockEntity chest, CompoundTag data) {
        if (chest.getLootTable() != null) {
            data.putString("table", chest.getLootTable().location().toString());
            data.putLong("seed", chest.getLootTableSeed());
        } else {
            var items = NonNullList.withSize(chest.getContainerSize(), ItemStack.EMPTY);
            for (int i = 0; i < items.size(); i++) items.set(i, chest.getItem(i).copy());
            ContainerHelper.saveAllItems(data, items, player.registryAccess());
        }
    }

    static boolean restore(ServerPlayer player, BlockEntity entity, CompoundTag data) {
        if (!(entity instanceof ChestBlockEntity chest)
                || chest.getLootTable() != null) return false;
        if (!chest.isEmpty()) return false;
        if (data.contains("table")) {
            var key = ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.parse(data.getString("table")));
            chest.setLootTable(key, data.getLong("seed"));
        } else {
            var items = NonNullList.withSize(chest.getContainerSize(), ItemStack.EMPTY);
            ContainerHelper.loadAllItems(data, items, player.registryAccess());
            for (int i = 0; i < items.size(); i++) chest.setItem(i, items.get(i));
        }
        chest.setChanged();
        return true;
    }
}
