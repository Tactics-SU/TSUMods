package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import su.tactics.tsubiters.Biter;

/** Only cleanup identities persist. Schedule, AI, telemetry and tickets never resume after restart. */
final class WaveOwnership extends SavedData {
    private static final String RUN = "tsubiters:wave_run", WAVE = "tsubiters:wave_number";
    private static final Factory<WaveOwnership> FACTORY = new Factory<>(WaveOwnership::new, WaveOwnership::read);
    private final Map<UUID, Integer> outstanding = new LinkedHashMap<>();
    private UUID run;

    static WaveOwnership get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "tsubiters_wave_ownership");
    }

    UUID run() { return run; }
    int size() { return outstanding.size(); }
    List<UUID> identities() { return new ArrayList<>(outstanding.keySet()); }

    void begin(UUID run) {
        if (!outstanding.isEmpty()) throw new IllegalStateException("previous cleanup still has UUIDs");
        this.run = run;
        setDirty();
    }

    static void tag(Biter mob, UUID run, int wave) {
        mob.getPersistentData().putUUID(RUN, run);
        mob.getPersistentData().putInt(WAVE, wave);
    }

    void add(Biter mob, int wave) {
        if (outstanding.size() >= WaveRules.MAX_TOTAL) throw new IllegalStateException("ownership cap");
        outstanding.put(mob.getUUID(), wave);
        setDirty();
    }

    boolean owns(Biter mob) { return owns(mob, null); }

    boolean owns(Biter mob, WaveArrival arrival) {
        var uuid = mob.getUUID();
        var wave = outstanding.get(uuid);
        if (run == null || wave == null || (arrival != null && !arrival.matches(uuid, run, wave))) return false;
        var data = mob.getPersistentData();
        return data.hasUUID(RUN) && run.equals(data.getUUID(RUN)) && data.contains(WAVE, Tag.TAG_INT)
                && data.getInt(WAVE) == wave;
    }

    void resolved(Biter mob) {
        if (owns(mob)) {
            outstanding.remove(mob.getUUID());
            setDirty();
        }
    }

    static WaveOwnership read(CompoundTag data, HolderLookup.Provider unused) {
        var result = new WaveOwnership();
        if (data.hasUUID("run")) {
            result.run = data.getUUID("run");
            var list = data.getList("members", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(list.size(), WaveRules.MAX_TOTAL); i++) {
                var entry = list.getCompound(i);
                int wave = entry.getInt("wave");
                if (entry.hasUUID("uuid") && wave >= 1 && wave <= WaveRules.MAX_WAVES)
                    result.outstanding.put(entry.getUUID("uuid"), wave);
            }
        }
        return result;
    }

    @Override public CompoundTag save(CompoundTag data, HolderLookup.Provider unused) {
        if (run != null) data.putUUID("run", run);
        var list = new ListTag();
        outstanding.forEach((uuid, wave) -> {
            var row = new CompoundTag();
            row.putUUID("uuid", uuid);
            row.putInt("wave", wave);
            list.add(row);
        });
        data.put("members", list);
        return data;
    }
}
