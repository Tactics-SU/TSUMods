package dk.blueprint;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.UUID;

/** Предметы с компонентами остаются на сервере. Новая копия Lootr получает
 * свой UUID и собственную историю открытий. Записи неизменяемы после создания. */
final class LootVault extends SavedData {
    private final CompoundTag entries;

    private LootVault(CompoundTag entries) {
        this.entries = entries;
    }

    static LootVault get(ServerPlayer player) {
        return player.server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(() -> new LootVault(new CompoundTag()),
                        (data, provider) -> new LootVault(data), null), "blueprint_loot");
    }

    UUID store(CompoundTag data) {
        UUID id = UUID.randomUUID();
        entries.put(id.toString(), data);
        setDirty();
        return id;
    }

    CompoundTag read(UUID id) {
        return entries.getCompound(id.toString());
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        return entries.copy();
    }
}
