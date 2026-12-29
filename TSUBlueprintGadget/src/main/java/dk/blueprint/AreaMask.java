package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.BitSet;

/** Each horizontal X/Z slice is contiguous, starting at the lowest Y. */
record AreaMask(int width, int depth, int height) {
    static final String LEGACY = "blueprint_area";
    static final String AIR = "blueprint_air";

    static BitSet air(CompoundTag data) {
        return BitSet.valueOf(data.getByteArray(AIR));
    }

    static final String KEY = "blueprint_volume";
    static final int MAX_BYTES = 48000;

    static AreaMask of(CompoundTag data) {
        return of(BG2Data.readBlockPos(data, "startpos"), BG2Data.readBlockPos(data, "endpos"));
    }

    static AreaMask of(BlockPos a, BlockPos b) {
        return new AreaMask(Math.abs(a.getX() - b.getX()) + 1, Math.abs(a.getZ() - b.getZ()) + 1,
                Math.abs(a.getY() - b.getY()) + 1);
    }

    boolean contains(BlockPos offset) {
        return offset.getX() >= 0 && offset.getX() < width && offset.getY() >= 0 && offset.getY() < height
                && offset.getZ() >= 0 && offset.getZ() < depth;
    }

    int plane() { return width * depth; }
    int volume() { return plane() * height; }

    int index(BlockPos p, BlockPos min) {
        return column(p, min) + plane() * (p.getY() - min.getY());
    }

    BitSet expand(BitSet columns) {
        var result = new BitSet();
        if (!columns.isEmpty())
            for (int y = 0; y < height; y++)
                for (int i = columns.nextSetBit(0); i >= 0; i = columns.nextSetBit(i + 1))
                    result.set(i + y * plane());
        return result;
    }

    void migrate(CompoundTag data) {
        if (!data.contains(LEGACY)) return;
        var old = BitSet.valueOf(data.getByteArray(LEGACY));
        if (old.length() > plane() || !data.contains(LEGACY, net.minecraft.nbt.Tag.TAG_BYTE_ARRAY))
            throw new IllegalArgumentException("Invalid legacy column mask");
        data.putByteArray(KEY, expand(old).toByteArray());
        data.remove(LEGACY);
    }

    int column(BlockPos p, BlockPos min) {
        return p.getX() - min.getX() + width * (p.getZ() - min.getZ());
    }

    // At the first end a centred strip has one half clipped by the boundary.
    // Verify the whole pattern before enabling width changes on a saved freehand mask.
    int diagonalShape(BitSet mask) {
        if (mask.isEmpty()) return 0;
        int cross = Math.min(width, depth), stride = width >= depth ? width : 1;
        boolean rising = mask.get(0);
        int run = 0;
        while (run < cross && !mask.get((rising ? cross - 1 - run : run) * stride)) run++;
        if (run == 0 || run > 256) return 0;
        int span = run * 2 - 1;
        return mask.equals(diagonal(rising, span)) ? (rising ? -span : span) : 0;
    }

    BitSet diagonal(boolean rising, int span) {
        var outside = new BitSet();
        // One centre per slice along the longer axis, also for non-square bounds.
        boolean alongX = width >= depth;
        int length = Math.max(width, depth), cross = Math.min(width, depth);
        for (int i = 0; i < length; i++) {
            int middle = Math.round(i * (cross - 1f) / Math.max(1, length - 1));
            if (rising) middle = cross - 1 - middle;
            for (int j = 0; j < cross; j++)
                if (Math.abs(j - middle) > span / 2)
                    outside.set(alongX ? i + width * j : j + width * i);
        }
        return expand(outside);
    }

    BitSet transform(BitSet mask, BlueprintTransform step) {
        var extent = new BlockPos(width - 1, 0, depth - 1);
        var result = new BitSet();
        for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1))
            result.set(step.index(i % plane(), extent) + i / plane() * plane());
        return result;
    }

    static BitSet read(CompoundTag data) {
        return BitSet.valueOf(data.getByteArray(KEY));
    }

    static CompoundTag attach(CompoundTag data, BitSet mask) {
        return data == null ? null : attach(data, mask, air(data));
    }

    static CompoundTag attach(CompoundTag data, BitSet mask, BitSet clear) {
        if (data == null || mask.isEmpty() && clear.isEmpty() && !data.contains(KEY) && !data.contains(AIR)) return data;
        var grid = of(data);
        if (mask.length() > grid.volume() || clear.length() > grid.volume()) return null;
        var result = data.copy();
        if (clear.isEmpty()) result.remove(AIR);
        else result.putByteArray(AIR, clear.toByteArray());
        if (mask.isEmpty()) result.remove(KEY);
        else result.putByteArray(KEY, mask.toByteArray());
        if (!GadgetStorage.validModel(result)) return null;
        for (var c : working(result)) if (!c.state.isAir()) return result;
        return null;
    }

    // Only the catalogue keeps editable hidden content. BG2 needs a dense volume
    // through save/load and rotation. Void air survives both and is never excavated.
    static ArrayList<StatePos> working(CompoundTag data) {
        var cells = FillPlan.read(data).apply(BG2Data.statePosListFromNBTMapArray(data));
        var mask = read(data);
        var clear = air(data);
        if (RailPlan.blocked(cells) || mask.isEmpty() && clear.isEmpty()) return cells;
        var grid = of(data);
        var min = cells.getFirst().pos;
        PairedBlocks.extendMask(cells, grid, mask);
        clear.andNot(mask);
        mask.or(clear);
        PairedBlocks.extendMask(cells, grid, mask);
        cells.replaceAll(c -> {
            int index = grid.index(c.pos, min);
            if (!mask.get(index)) return c;
            var block = clear.get(index) ? Blocks.AIR : Blocks.VOID_AIR;
            return new StatePos(block.defaultBlockState(), c.pos);
        });
        if (cells instanceof RailPlan plan)
            return new RailPlan(cells, plan.arcs.stream().filter(a ->
                    !mask.get(grid.index(a.a().pos(), min)) && !mask.get(grid.index(a.b().pos(), min))).toList());
        return cells;
    }
}
