package su.tactics.colonyloading;

import net.minecraft.nbt.CompoundTag;

/** Stored inside the colony's own NBT. Never looked up by a recycled numeric ID. */
public interface ColonyData {
    CompoundTag tsucl$get();
    void tsucl$set(CompoundTag data);
}
