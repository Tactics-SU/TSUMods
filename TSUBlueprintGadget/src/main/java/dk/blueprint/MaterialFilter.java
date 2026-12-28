package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetUtils;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

final class MaterialFilter {
    static final int LIMIT = 512;

    enum Removal {
        AUTO, AIR, SKIP;

        static final String KEY = "blueprint_removal";

        static Removal read(CompoundTag tag) {
            if (!tag.contains(KEY)) return AUTO;
            for (var rule : values()) if (rule.name().equals(tag.getString(KEY))) return rule;
            return null;
        }

        BlockState replacement(BlockState state) {
            boolean skip = this == SKIP || this == AUTO && net.minecraft.world.level.block.Block.isShapeFullBlock(
                    state.getShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
            return (skip ? Blocks.VOID_AIR : Blocks.AIR).defaultBlockState();
        }
    }

    record Resource(String id, ItemStack stack) {}

    static int units(BlockState state) {
        if (PairedBlocks.secondary(state)) return 0;
        var type = net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE;
        if (state.hasProperty(type) && DecorCell.domum(state)
                && state.getValue(type) == net.minecraft.world.level.block.state.properties.SlabType.DOUBLE) return 2;
        if (state.getBlock() instanceof net.minecraft.world.level.block.CandleBlock)
            return state.getValue(net.minecraft.world.level.block.CandleBlock.CANDLES);
        var layers = net.minecraft.world.level.block.state.properties.BlockStateProperties.LAYERS;
        return state.hasProperty(layers) && DecorCell.copycat(state) ? state.getValue(layers) : 1;
    }

    static Resource resource(BlockState state, Player player) {
        var stack = GadgetUtils.getItemForBlock(state, player.level(), BlockPos.ZERO, player);
        if (stack.isEmpty()) stack = state.getBlock().asItem().getDefaultInstance();
        String id =
                stack.isEmpty()
                        ? "block/" + BuiltInRegistries.BLOCK.getKey(state.getBlock())
                        : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return new Resource(id, stack);
    }

    static ListTag encode(Collection<String> ids) {
        var list = new ListTag();
        for (String id : ids) list.add(StringTag.valueOf(id));
        return list;
    }

    static Set<String> read(CompoundTag request) {
        var result = new LinkedHashSet<String>();
        for (var entry : request.getList("excluded", Tag.TAG_STRING))
            result.add(entry.getAsString());
        return result;
    }

    // Сохраняем размеры плотного массива BG2. AIR расчищает клетку, VOID_AIR защищает её.
    static CompoundTag apply(Player player, CompoundTag data, Set<String> excluded, int[] removed) {
        return apply(player, data, excluded, removed, Removal.AUTO);
    }

    static CompoundTag apply(Player player, CompoundTag data, Set<String> excluded, int[] removed, Removal rule) {
        if (excluded.isEmpty() && removed.length == 0) return data;
        int[] source = data.getIntArray("statelist");
        var holes = new BitSet(source.length);
        for (int index : removed) {
            if (index < 0 || index >= source.length || holes.get(index)) return null;
            holes.set(index);
        }
        var states =
                StatePos.getBlockStateMapFromNBT(data.getList("blockstatemap", Tag.TAG_COMPOUND));
        // В плотном массиве BG2 сначала меняется X, затем Y, затем Z.
        if (!holes.isEmpty() && states.stream().anyMatch(PairedBlocks::supported)) {
            var grid = AreaMask.of(data);
            for (int i : removed) {
                var state = states.get(source[i]);
                if (!PairedBlocks.supported(state)) continue;
                var other = new BlockPos(i % grid.width(), i / grid.width() % grid.height(),
                        i / grid.width() / grid.height()).relative(PairedBlocks.direction(state));
                if (!grid.contains(other)) continue;
                int partner = other.getX() + grid.width() * (other.getY() + grid.height() * other.getZ());
                if (states.get(source[partner]) == PairedBlocks.mate(state)) holes.set(partner);
            }
        }
        var palette = new ArrayList<BlockState>();
        var indices = new HashMap<BlockState, Integer>();
        var remaining = new HashSet<>(excluded);
        int[] remap = new int[states.size()];
        for (int i = 0; i < states.size(); i++) {
            var state = states.get(i);
            if (!state.isAir()) {
                String id = resource(state, player).id();
                if (excluded.contains(id)) {
                    remaining.remove(id);
                    state = rule.replacement(state);
                }
            }
            if (!indices.containsKey(state)) {
                indices.put(state, palette.size());
                palette.add(state);
            }
            remap[i] = indices.get(state);
        }
        var result = data.copy();
        if (data.contains(DecorData.KEY) && !excluded.isEmpty()) {
            var decorated = BG2Data.statePosListFromNBTMapArray(data);
            for (int i = 0; i < decorated.size(); i++) {
                if (!(decorated.get(i) instanceof DecorCell d) || d.parts.isEmpty()) continue;
                var id = DomumDecor.id(DomumDecor.stack(d));
                if (excluded.contains(id)) {
                    holes.set(i);
                    remaining.remove(id);
                }
            }
        }
        LootFrames.filter(result, excluded, remaining);
        if (!remaining.isEmpty()) return null;
        int[] cells = result.getIntArray("statelist");
        if (!holes.isEmpty()) {
            for (int i = holes.nextSetBit(0); i >= 0; i = holes.nextSetBit(i + 1)) {
                if (states.get(cells[i]).isAir()) return null;
                var air = rule.replacement(states.get(cells[i]));
                cells[i] = indices.computeIfAbsent(air, key -> {
                    palette.add(key);
                    return palette.size() - 1;
                });
            }
        }
        boolean occupied = false;
        for (int i = 0; i < cells.length; i++) {
            if (!holes.get(i)) cells[i] = remap[cells[i]];
            occupied |= !palette.get(cells[i]).isAir();
        }
        if (!occupied) return null;
        result.put("blockstatemap", StatePos.getBlockStateNBT(palette));
        if (result.contains(DecorData.KEY)) {
            var decorated = BG2Data.statePosListFromNBTMapArray(result);
            result.remove(DecorData.KEY);
            DecorData.save(decorated, result);
        }
        if (result.contains(RailPlan.KEY)) {
            var cellsWithTracks = BG2Data.statePosListFromNBTMapArray(result);
            result.remove(RailPlan.KEY);
            RailPlan.save(cellsWithTracks, result);
        }
        return result;
    }
}
