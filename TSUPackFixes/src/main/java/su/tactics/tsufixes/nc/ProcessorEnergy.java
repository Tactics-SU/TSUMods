package su.tactics.tsufixes.nc;

import igentuman.nc.handler.energy.LargeEnergyStorage;
import java.util.function.IntSupplier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;

/** Capacity is nominal; existing energy above it remains available to the recipe. */
public final class ProcessorEnergy extends LargeEnergyStorage {
    private final IntSupplier upgradeCount;
    private final Runnable dirty;

    public ProcessorEnergy(long maxIn, long maxOut, IntSupplier upgradeCount, Runnable dirty) {
        super(ProcessorRules.BASE_FE, maxIn, maxOut);
        this.upgradeCount = upgradeCount;
        this.dirty = dirty;
    }

    @Override public long getMaxEnergyStoredL() {
        return ProcessorRules.BASE_FE + ProcessorRules.UPGRADE_FE * Math.max(0, upgradeCount.getAsInt());
    }

    // NC's catalyst refresh tries to install its own, weaker capacity and clamps charge.
    @Override public void setCapacity(long ignored) {}

    @Override public void setEnergyStored(long requested) {
        long next = Math.clamp(requested, 0, Math.max(energy, getMaxEnergyStoredL()));
        if (next != energy) {
            energy = next;
            dirty.run();
        }
    }

    @Override public long receiveEnergyL(long requested, boolean simulate) {
        if (requested <= 0 || !canReceive()) return 0;
        long accepted = Math.min(Math.max(0, getMaxEnergyStoredL() - energy), Math.min(maxReceive, requested));
        if (!simulate && accepted > 0) setEnergyStored(energy + accepted);
        return accepted;
    }

    @Override public long extractEnergyL(long requested, boolean simulate) {
        if (requested <= 0 || !canExtract()) return 0;
        long extracted = Math.min(energy, Math.min(maxExtract, requested));
        if (!simulate && extracted > 0) setEnergyStored(energy - extracted);
        return extracted;
    }

    @Override public Tag serializeNBT(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putLong("energy", energy);
        tag.putLong("capacity", getMaxEnergyStoredL());
        return tag;
    }

    @Override public void deserializeNBT(HolderLookup.Provider registries, Tag nbt) {
        if (nbt instanceof CompoundTag tag) energy = Math.max(0, tag.getLong("energy"));
        else if (nbt instanceof LongTag old) energy = Math.max(0, old.getAsLong());
    }
}
