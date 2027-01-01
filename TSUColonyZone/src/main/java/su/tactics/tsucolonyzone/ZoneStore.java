package su.tactics.tsucolonyzone;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;

public final class ZoneStore extends SavedData {
    private static final String STORAGE_KEY = "colonyzone";
    private static final Factory<ZoneStore> FACTORY = new Factory<>(ZoneStore::new, ZoneStore::load, null);
    private final Map<BlockPos, Zone> zones = new HashMap<>();
    private List<Zone> previews = List.of();
    private List<AABB> pathVolumes = List.of();
    private long revision;

    /** Access only on the owning server thread. Paths receive immutable copies, not this store. */
    public static ZoneStore get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, STORAGE_KEY);
    }
    public Zone at(BlockPos pos) { return zones.get(pos); }
    public List<Zone> previews() { return previews; }
    public List<AABB> pathVolumes() { return pathVolumes; }
    public long revision() { return revision; }

    public void put(Zone zone) {
        if (!zone.equals(zones.put(zone.anchor(), zone))) changed();
    }
    public void remove(BlockPos pos) {
        if (zones.remove(pos) != null) changed();
    }
    private void changed() {
        rebuild();
        revision++;
        setDirty();
    }
    private void rebuild() {
        previews = zones.values().stream().filter(Zone::preview).toList();
        pathVolumes = zones.values().stream().map(Zone::volume).toList();
    }
    private static ZoneStore load(CompoundTag root, HolderLookup.Provider provider) {
        ZoneStore store = new ZoneStore();
        for (Tag tag : root.getList("zones", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) tag;
            if (!t.contains("pos", Tag.TAG_LONG) || !t.contains("n", Tag.TAG_INT) || !t.contains("e", Tag.TAG_INT)
                || !t.contains("w", Tag.TAG_INT) || !t.contains("s", Tag.TAG_INT) || !t.contains("u", Tag.TAG_INT)
                || !t.contains("d", Tag.TAG_INT)) continue;
            int n = t.getInt("n"), e = t.getInt("e"), w = t.getInt("w"), s = t.getInt("s"), u = t.getInt("u"), d = t.getInt("d");
            if (!Zone.validOffsets(n, e, w, s, u, d)) continue;
            Zone zone = new Zone(BlockPos.of(t.getLong("pos")), n, e, w, s, u, d, t.getBoolean("preview"));
            store.zones.put(zone.anchor(), zone);
        }
        store.rebuild();
        return store;
    }
    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider provider) {
        ListTag saved = new ListTag();
        for (Zone z : zones.values()) {
            CompoundTag t = new CompoundTag();
            t.putLong("pos", z.anchor().asLong());
            t.putInt("n", z.n()); t.putInt("e", z.e()); t.putInt("w", z.w());
            t.putInt("s", z.s()); t.putInt("u", z.u()); t.putInt("d", z.d());
            t.putBoolean("preview", z.preview());
            saved.add(t);
        }
        root.put("zones", saved);
        return root;
    }
}
