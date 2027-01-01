package su.tactics.tsufixes.nc;

import igentuman.nc.handler.SlotModePair.SlotMode;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

public final class ChemicalSlots {
    private static final String SCHEMA = "tsufixes_nc_chemical_slots";
    private static final int OLD = 2; // ENERGY + SPEED; no items before them in 1.3.6
    private static final int NEW = 3;

    public static void mark(CompoundTag tag) {
        tag.putInt(SCHEMA, 1);
    }

    /** Transform a copy of the input tag, once; fluid side modes have their own index space. */
    public static CompoundTag migrate(CompoundTag source) {
        if (source.contains(SCHEMA, Tag.TAG_INT)) return source;
        CompoundTag tag = source.copy();
        CompoundTag itemHandler = tag.getCompound("ContentHandler").getCompound("ItemHandler");
        CompoundTag inventory = itemHandler.getCompound("Items");
        if (inventory.getInt("Size") == OLD) {
            ListTag items = inventory.getList("Items", Tag.TAG_COMPOUND);
            for (int i = 0; i < items.size(); ++i) {
                CompoundTag stack = items.getCompound(i);
                int slot = stack.getInt("Slot");
                if (slot >= 0 && slot < OLD) stack.putInt("Slot", slot + 1);
            }
            inventory.putInt("Size", NEW);
        }
        CompoundTag sides = itemHandler.getCompound("SideMap");
        for (int face = 0; face < 6; face++) {
            CompoundTag side = sides.getCompound("Side" + face);
            int[] pairs = side.getIntArray("pairs");
            if (pairs.length == OLD) {
                side.putIntArray("pairs", new int[] {SlotMode.INPUT.ordinal() * 100,
                        pairs[0] / 100 * 100 + 1, pairs[1] / 100 * 100 + 2});
            }
        }
        mark(tag);
        return tag;
    }

    private ChemicalSlots() {}
}
