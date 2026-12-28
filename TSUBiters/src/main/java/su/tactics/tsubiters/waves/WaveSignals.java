package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/** Server-side search bearings, not combat targets or permission to damage a block. */
public final class WaveSignals {
    private static final int PERIOD = 20, MAX_SIGNALS = 64;
    private final ServerLevel level;
    private final UUID series;
    private final int wave;
    private final Choice area;
    private List<Choice> current = List.of();
    private long next = Long.MIN_VALUE;

    public enum Cause { POLLUTION, THREAT, OTHER }
    record Choice(Vec3 focus, int priority, String kind) {}

    /**
     * Posted on the NeoForge game bus once per deploying group per sample, on the server thread.
     * Offer only still-relevant facts already known to this wave in this level. No chunk loads,
     * scanning for hidden entities, or refreshing their positions through walls. A provider must
     * re-offer a cause on each query. The manual command alone supplies only the search area.
     */
    public static final class Query extends Event {
        private final ServerLevel level;
        private final UUID series;
        private final int wave;
        private final Vec3 area;
        private final ArrayList<Choice> candidates = new ArrayList<>();
        private final Thread owner = Thread.currentThread();
        private boolean closed;

        Query(ServerLevel level, UUID series, int wave, Vec3 area) {
            this.level = level;
            this.series = series;
            this.wave = wave;
            this.area = area;
        }

        public ServerLevel level() { return level; }
        public UUID series() { return series; }
        public int wave() { return wave; }
        public Vec3 area() { return area; }

        /** Highest positive priority wins. Ties are resolved by each member from its own position. */
        public boolean offer(Cause cause, Vec3 knownPosition, int priority) {
            if (Thread.currentThread() != owner || closed || cause == null || knownPosition == null || priority < 1
                    || !(area.distanceToSqr(knownPosition) <= 64 * 64)) return false;
            if (!candidates.isEmpty()) {
                int best = candidates.getFirst().priority();
                if (priority < best) return false;
                if (priority > best) candidates.clear();
            }
            var candidate = new Choice(knownPosition, priority, cause.name());
            if (candidates.contains(candidate)) return true;
            if (candidates.size() >= MAX_SIGNALS) return false;
            candidates.add(candidate);
            return true;
        }

        List<Choice> finish() {
            closed = true;
            return List.copyOf(candidates);
        }
    }

    WaveSignals(ServerLevel level, UUID series, int wave, Vec3 center) {
        this.level = level;
        this.series = series;
        this.wave = wave;
        this.area = new Choice(Objects.requireNonNull(center), 0, "ORDER_AREA");
    }

    void refresh(long tick) {
        if (tick < next) return;
        var query = new Query(level, series, wave, area.focus());
        try {
            NeoForge.EVENT_BUS.post(query);
        } finally {
            current = query.finish();
        }
        next = tick + PERIOD;
    }

    boolean sampledAt(long tick) { return next != Long.MIN_VALUE && next - PERIOD == tick; }

    /** Same immutable sample for deployment and raid. Never sample once per member. */
    List<Choice> current() { return current; }

    Choice choose(Vec3 position) {
        return choose(current, area, position);
    }

    static Choice choose(List<Choice> strongest, Choice area, Vec3 position) {
        Choice chosen = area;
        double distance = Double.POSITIVE_INFINITY;
        for (var c : strongest) {
            double d = position.distanceToSqr(c.focus());
            if (d < distance) {
                chosen = c;
                distance = d;
            }
        }
        return chosen;
    }
}
