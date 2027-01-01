package lab.craftoria.roxycompat.client;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;

public final class ResidentMask {
    private ResidentMask() {}

    public static void fill(Long2IntOpenHashMap resident, LongSet hidden, LongSet visible) {
        visible.clear();
        for (var it = resident.keySet().iterator(); it.hasNext();) {
            long section = it.nextLong();
            if (!hidden.contains(section)) visible.add(section);
        }
    }
}
