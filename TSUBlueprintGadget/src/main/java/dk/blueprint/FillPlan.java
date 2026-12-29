package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.GadgetUtils;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;

import java.util.ArrayList;
import java.util.BitSet;

// occupied is a subset of all material markers in cells.
record FillPlan(BitSet cells, Block block, BitSet occupied, Block lining) {
    FillPlan(BitSet cells, Block block) {
        this(cells, block, new BitSet(), Blocks.DIRT);
    }

    java.util.List<Block> materials() {
        if (cells.isEmpty()) return java.util.List.of();
        if (occupied.isEmpty()) return java.util.List.of(block);
        if (cells.equals(occupied) || block == lining) return java.util.List.of(lining);
        return java.util.List.of(block, lining);
    }

    boolean allowed(Level level) {
        return allowed(block, level) && (occupied.isEmpty() || allowed(lining, level));
    }
    static final String KEY = "blueprint_fill";
    static final FillPlan NONE = new FillPlan(new BitSet(), Blocks.COBBLESTONE);

    static boolean allowed(Block block, Level level) {
        if (block == null || !(block.asItem() instanceof BlockItem item) || item.getBlock() != block
                || block instanceof FallingBlock || block instanceof net.minecraft.world.level.block.GameMasterBlock)
            return false;
        var state = block.defaultBlockState();
        return !state.hasBlockEntity() && state.getFluidState().isEmpty() && !state.canBeReplaced()
                && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                && GadgetUtils.isValidBlockState(state, level, BlockPos.ZERO);
    }

    static FillPlan read(CompoundTag data) {
        if (!data.contains(KEY)) return NONE;
        var tag = data.getCompound(KEY);
        if (!tag.contains("cells", net.minecraft.nbt.Tag.TAG_BYTE_ARRAY)
                || tag.getByteArray("cells").length > AreaMask.MAX_BYTES) return null;
        var id = ResourceLocation.tryParse(tag.getString("block"));
        if (id == null) return null;
        var block = BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
        if (block == null) return null;
        var bits = BitSet.valueOf(tag.getByteArray("cells"));
        if (!tag.contains("occupied")) return bits.isEmpty() ? NONE : new FillPlan(bits, block);
        if (!tag.contains("occupied", net.minecraft.nbt.Tag.TAG_BYTE_ARRAY)
                || tag.getByteArray("occupied").length > AreaMask.MAX_BYTES) return null;
        var occupied = BitSet.valueOf(tag.getByteArray("occupied"));
        if (occupied.isEmpty() || occupied.stream().anyMatch(i -> !bits.get(i))) return null;
        var lining = ResourceLocation.tryParse(tag.getString("lining"));
        return lining == null ? null : BuiltInRegistries.BLOCK.getOptional(lining)
                .map(b -> new FillPlan(bits, block, occupied, b)).orElse(null);
    }

    static void importMarkers(CompoundTag data) {
        if (!data.contains(FillCell.KEY)) return;
        var list = com.direwolf20.buildinggadgets2.common.worlddata.BG2Data.statePosListFromNBTMapArray(data);
        var grid = AreaMask.of(data);
        var bits = new BitSet();
        var occupied = new BitSet();
        Block material = null, lining = Blocks.DIRT;
        for (var c : list) if (c instanceof FillCell marker) {
            int index = grid.index(c.pos, list.getFirst().pos);
            if (marker.occupied) {
                if (!occupied.isEmpty() && !c.state.is(lining)) throw new IllegalArgumentException("Mixed lining");
                lining = c.state.getBlock();
                occupied.set(index);
            } else {
                if (material != null && !c.state.is(material)) throw new IllegalArgumentException("Mixed fill");
                material = c.state.getBlock();
            }
            bits.set(index);
        }
        data.remove(FillCell.KEY);
        data.remove(FillCell.OCCUPIED);
        if (!bits.isEmpty()) new FillPlan(bits, material == null ? Blocks.COBBLESTONE : material, occupied, lining).write(data);
    }

    void write(CompoundTag data) {
        var tag = new CompoundTag();
        tag.putString("block", BuiltInRegistries.BLOCK.getKey(block).toString());
        tag.putByteArray("cells", cells.toByteArray());
        if (!occupied.isEmpty()) {
            tag.putByteArray("occupied", occupied.toByteArray());
            tag.putString("lining", BuiltInRegistries.BLOCK.getKey(lining).toString());
        }
        data.put(KEY, tag);
    }

    FillPlan transform(AreaMask grid, BlueprintTransform step) {
        return cells.isEmpty() ? NONE : new FillPlan(grid.transform(cells, step), block, grid.transform(occupied, step), lining);
    }

    ArrayList<StatePos> apply(ArrayList<StatePos> list) {
        if (cells.isEmpty() || list.isEmpty() || RailPlan.blocked(list)) return list;
        var min = list.getFirst().pos;
        var grid = AreaMask.of(min, list.getLast().pos);
        list.replaceAll(c -> {
            int index = grid.index(c.pos, min);
            if (!cells.get(index)) return c;
            boolean replace = occupied.get(index);
            return new FillCell(new StatePos((replace ? lining : block).defaultBlockState(), c.pos), replace);
        });
        if (list instanceof RailPlan plan)
            return new RailPlan(list, plan.arcs.stream().filter(a ->
                    !cells.get(grid.index(a.a().pos(), min)) && !cells.get(grid.index(a.b().pos(), min))).toList());
        return list;
    }
}
