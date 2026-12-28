package dk.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.loot.LootTable;
import noobanidus.mods.lootr.common.api.data.blockentity.ILootrBlockEntity;
import noobanidus.mods.lootr.common.api.data.ILootrInfo;
import noobanidus.mods.lootr.common.api.LootrAPI;
import noobanidus.mods.lootr.common.api.registry.LootrRegistry;
import noobanidus.mods.lootr.common.block.entity.LootrDecoratedPotBlockEntity;
import noobanidus.mods.lootr.common.entity.LootrItemFrame;

/** Граница необязательной интеграции. Не открываем личные инвентари игроков:
 * сохраняем только исходную таблицу или фиксированный набор предметов. */
final class LootrBridge {
    private static ILootrBlockEntity resolve(BlockEntity entity) {
        if (entity == null) return null;
        var provider = LootrAPI.resolveBlockEntity(entity);
        return provider != null ? provider : entity instanceof ILootrBlockEntity direct ? direct : null;
    }

    static boolean special(BlockEntity entity) {
        return resolve(entity) != null;
    }

    static boolean special(ItemFrame frame) {
        return frame.getType() == LootrRegistry.getItemFrame() || LootrAPI.resolveEntity(frame) != null;
    }

    // Состояние открытия бочки и прогресс расчистки относятся к исходному миру.
    static BlockState initialState(BlockState state) {
        if (state.hasProperty(BlockStateProperties.OPEN)) state = state.setValue(BlockStateProperties.OPEN, false);
        if (state.hasProperty(BlockStateProperties.DUSTED)) state = state.setValue(BlockStateProperties.DUSTED, 0);
        return state;
    }

    static void capture(ServerPlayer player, BlockEntity entity, CompoundTag data) {
        var info = resolve(entity);
        if (info == null) return;
        data.putBoolean("lootr", true);
        if (entity instanceof LootrDecoratedPotBlockEntity pot)
            pot.getDecorations().save(data);
        if (info.isInfoReferenceInventory()) {
            var items = info.getInfoReferenceInventory();
            data.putBoolean("reference", true);
            if (items != null) ContainerHelper.saveAllItems(data, items, player.registryAccess());
        } else saveTable(info, data);
    }

    static void saveTable(ILootrInfo info, CompoundTag data) {
        var key = info.getInfoLootTable();
        if (key == null) return;
        data.putString("table", key.location().toString());
        data.putLong("seed", info.getInfoLootSeed());
    }

    // При randomise_seed=false игроки разделяют зерно одного контейнера.
    // Каждой новой постройке даём своё. 0 и -1 у Lootr означают случайный выбор.
    static long newSeed(ServerLevel level, CompoundTag source) {
        long seed;
        do {
            seed = level.random.nextLong();
        } while (seed == 0 || seed == -1 || seed == source.getLong("seed"));
        return seed;
    }

    static ResourceKey<LootTable> table(CompoundTag data) {
        return ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.parse(data.getString("table")));
    }

    static boolean restore(ServerPlayer player, BlockEntity entity, CompoundTag data) {
        var info = resolve(entity);
        if (!player.isCreative() || info == null || info.hasBeenOpened()) return false;
        // API горшка отдаёт адаптер только для чтения. Меняем лишь орнамент
        // в собственных свежих данных целевого блока, сохраняя его идентичность.
        if (entity instanceof LootrDecoratedPotBlockEntity && data.contains("decorations")) {
            var target = entity.saveWithoutMetadata(player.registryAccess());
            target.put("decorations", data.get("decorations").copy());
            entity.loadWithComponents(target, player.registryAccess());
        }
        if (data.contains("table")) {
            info.setLootTableInternal(table(data), newSeed(player.serverLevel(), data));
        } else if (data.getBoolean("reference") || data.contains("Items")) {
            var items = NonNullList.withSize(info.getInfoContainerSize(), ItemStack.EMPTY);
            ContainerHelper.loadAllItems(data, items, player.registryAccess());
            info.setInfoReferenceInventory(items);
        }
        entity.setChanged();
        var state = entity.getBlockState();
        player.serverLevel().sendBlockUpdated(entity.getBlockPos(), state, state, 3);
        return true;
    }

    static ItemStack display(ItemFrame frame) {
        var info = LootrAPI.resolveEntity(frame);
        if (info == null && frame instanceof LootrItemFrame direct) info = direct;
        var items = info == null ? null : info.getInfoReferenceInventory();
        return items == null || items.isEmpty() ? frame.getItem() : items.getFirst();
    }

    static ItemFrame frame(ServerLevel level, BlockPos pos, Direction facing, ItemStack item) {
        var frame = new LootrItemFrame(level, pos, facing);
        frame.lootrSetItem(item);
        return frame;
    }
}
