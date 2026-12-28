package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Rotation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/** Привязываем рамки к опоре. В чертеже хранится только ссылка на данные мира.
 * Индекс в плотном массиве не меняется при переносе точки привязки. */
public class LootCell extends StatePos {
    static final String KEY = "blueprint_loot_v1";
    UUID loot;
    // Ключ "chest" в сохранении версии 0.6.0 сохраняем для совместимости.
    boolean creativeOnly;
    int turns;
    boolean mirrored;
    private int frames;

    int frameCounts() {
        return frames;
    }

    void frameCosts(boolean creative, java.util.function.BiConsumer<String, Integer> cost) {
        if (frames != 0) LootFrames.costs(frames, creative, cost);
    }

    static LootCell captured(StatePos cell, UUID id, boolean creativeOnly, ListTag attached) {
        var result = mark(cell, id, creativeOnly, 0);
        result.frames = attached == null ? 0 : LootFrames.counts(attached);
        return result;
    }

    LootCell(StatePos cell) {
        super(cell.state, cell.pos.immutable());
        if (cell instanceof LootCell other) {
            loot = other.loot;
            creativeOnly = other.creativeOnly;
            turns = other.turns;
            mirrored = other.mirrored;
            frames = other.frames;
        }
    }

    static LootCell mark(StatePos cell, UUID id, boolean creativeOnly, int turns) {
        var result = cell instanceof LootCell value ? value : new LootCell(cell);
        result.loot = id;
        result.creativeOnly = creativeOnly;
        result.turns = turns & 3;
        return result;
    }

    LootCell transformed(StatePos target, BlueprintTransform transform) {
        var orientation = new BlueprintTransform(turns | (mirrored ? 4 : 0)).then(transform);
        var result = mark(target, loot, creativeOnly, orientation.turns());
        result.mirrored = orientation.mirrored();
        result.frames = frames;
        return result;
    }

    static boolean skip(StatePos cell, Player player) {
        if (cell instanceof LootCell l && l.creativeOnly) return !player.isCreative() || l.state.isAir();
        // Старые схемы и BP1 могут содержать блок Lootr без записи хранилища.
        return !player.isCreative() && cell.state.hasBlockEntity()
                && net.minecraft.core.registries.BuiltInRegistries.BLOCK
                        .getKey(cell.state.getBlock()).getNamespace().equals("lootr");
    }

    public static ArrayList<StatePos> forPlayer(ArrayList<StatePos> cells, Player player) {
        if (cells == null || cells.stream().noneMatch(cell -> skip(cell, player))) return cells;
        var result = new ArrayList<StatePos>();
        for (var cell : cells) if (!skip(cell, player)) result.add(cell);
        return RailPlan.inherit(cells, result);
    }

    public static void save(List<StatePos> cells, CompoundTag tag) {
        if (cells == null || tag == null) return;
        var list = new ListTag();
        for (int i = 0; i < cells.size(); i++) {
            if (!(cells.get(i) instanceof LootCell cell) || cell.loot == null && !cell.creativeOnly) continue;
            var entry = new CompoundTag();
            entry.putInt("i", i);
            if (cell.loot != null) entry.putUUID("ref", cell.loot);
            entry.putBoolean("chest", cell.creativeOnly);
            entry.putInt("turn", cell.turns);
            if (cell.mirrored) entry.putBoolean("mirror", true);
            entry.putInt("frames", cell.frames);
            list.add(entry);
        }
        if (!list.isEmpty()) tag.put(KEY, list);
    }

    public static void load(CompoundTag tag, ArrayList<StatePos> cells) {
        for (var value : tag.getList(KEY, Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) value;
            int i = entry.getInt("i");
            if (i < 0 || i >= cells.size()) continue;
            var cell = cells.get(i);
            boolean creativeOnly = entry.getBoolean("chest");
            if (cell.state.isAir() && !creativeOnly) continue;
            cells.set(i, mark(cell, entry.hasUUID("ref") ? entry.getUUID("ref") : null,
                    creativeOnly, entry.getInt("turn")));
            ((LootCell) cells.get(i)).frames = entry.getInt("frames");
            ((LootCell) cells.get(i)).mirrored = entry.getBoolean("mirror");
        }
    }

    public static void rotate(List<StatePos> original, List<StatePos> rotated) {
        var map = new HashMap<BlockPos, LootCell>();
        for (var cell : original)
            if (cell instanceof LootCell l && (l.loot != null || l.creativeOnly))
                map.put(cell.pos.rotate(Rotation.CLOCKWISE_90), l);
        if (!map.isEmpty()) rotated.replaceAll(cell -> {
            var l = map.get(cell.pos);
            if (l == null) return cell;
            return l.transformed(cell, BlueprintTransform.RIGHT);
        });
    }
}
