package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Rotation;

import java.util.BitSet;
import java.util.HashMap;
import java.util.List;

/** Runtime marker on an ordinary paid block. Kept across BG2 save/load and wheel rotation. */
public final class FillCell extends StatePos {
    static final String KEY = "blueprint_fill_cells";

    static final String OCCUPIED = "blueprint_occupied_cells";
    public final boolean occupied;

    FillCell(StatePos cell) {
        this(cell, cell instanceof FillCell marker && marker.occupied);
    }

    public FillCell(StatePos cell, boolean occupied) {
        super(cell.state, cell.pos.immutable());
        this.occupied = occupied;
    }

    public static boolean keep(StatePos cell, net.minecraft.world.level.Level level, net.minecraft.core.BlockPos origin) {
        if (!(cell instanceof FillCell marker)) return false;
        return keepAt(marker, level, origin.offset(cell.pos));
    }

    public static boolean keepAt(FillCell marker, net.minecraft.world.level.Level level, net.minecraft.core.BlockPos target) {
        if (!level.hasChunkAt(target)) return true;
        var existing = level.getBlockState(target);
        return existing.hasBlockEntity() || (marker.occupied
                ? existing.isAir() || existing == marker.state : !existing.canBeReplaced());
    }

    public static void save(List<StatePos> cells, CompoundTag data) {
        if (cells == null || data == null || cells.isEmpty()) return;
        var bits = new BitSet();
        var occupied = new BitSet();
        // BG2 rotates positions in the old list order, then writes statelist in X/Y/Z order.
        var a = cells.getFirst().pos;
        var b = cells.getLast().pos;
        var grid = AreaMask.of(a, b);
        int minX = Math.min(a.getX(), b.getX()), minY = Math.min(a.getY(), b.getY());
        int minZ = Math.min(a.getZ(), b.getZ());
        for (var cell : cells) {
            if (!(cell instanceof FillCell marker)) continue;
            var p = cell.pos;
            int index = p.getX() - minX + grid.width() * (p.getY() - minY + grid.height() * (p.getZ() - minZ));
            bits.set(index);
            if (marker.occupied) occupied.set(index);
        }
        if (!occupied.isEmpty()) data.putByteArray(OCCUPIED, occupied.toByteArray());
        if (!bits.isEmpty()) data.putByteArray(KEY, bits.toByteArray());
    }

    public static void load(CompoundTag data, List<StatePos> cells) {
        if (!data.contains(KEY)) return;
        var bits = BitSet.valueOf(data.getByteArray(KEY));
        var occupied = BitSet.valueOf(data.getByteArray(OCCUPIED));
        for (int i = bits.nextSetBit(0); i >= 0 && i < cells.size(); i = bits.nextSetBit(i + 1)) {
            var c = cells.get(i);
            if (!c.state.isAir() && !(c instanceof LootCell)) cells.set(i, new FillCell(c, occupied.get(i)));
        }
    }

    public static void rotate(List<StatePos> source, List<StatePos> result) {
        var positions = new HashMap<net.minecraft.core.BlockPos, Boolean>();
        for (var c : source)
            if (c instanceof FillCell marker) positions.put(c.pos.rotate(Rotation.CLOCKWISE_90), marker.occupied);
        if (!positions.isEmpty()) result.replaceAll(c -> positions.containsKey(c.pos) ? new FillCell(c, positions.get(c.pos)) : c);
    }
}
