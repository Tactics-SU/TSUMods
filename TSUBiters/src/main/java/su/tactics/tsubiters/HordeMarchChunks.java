package su.tactics.tsubiters;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** Pure planner for this mod's desired remote chunk requests; not a chunk or march controller. */
public final class HordeMarchChunks {
    private static final int RADIUS = 1;

    private HordeMarchChunks() {}

    public enum Mode { PHYSICAL_WITHOUT_PLAYERS, PLAYERS_ONLY }

    public enum Availability {
        PLAYER_TICKING,  // Entity simulation assured independently by players, not by our own tickets.
        ELIGIBLE,        // Known eligible for a request; not evidence of entity ticks.
        UNAVAILABLE     // Unknown or cannot request; do not generate or assume it is safe to enter.
    }

    public enum Outcome { READY, PLAYERS_ONLY, WAIT_UNAVAILABLE, WAIT_BUDGET }

    public record Chunk(int x, int z) {}

    public record WorldChunk(String dimension, Chunk chunk) {
        public WorldChunk {
            Objects.requireNonNull(dimension);
            Objects.requireNonNull(chunk);
        }
    }

    public record March(String dimension, UUID id) {
        public March {
            Objects.requireNonNull(dimension);
            Objects.requireNonNull(id);
        }
    }

    /** Global peak of owned logical requests and maximum new ones per reconciliation. */
    public record Budget(int maxHeld, int maxAcquire) {
        public Budget {
            if (maxHeld < 0 || maxAcquire < 0) throw new IllegalArgumentException("negative budget");
        }
    }

    /** Only this planner's ownership. Same world/chunk can be shared by multiple marches. */
    public static final class Window {
        private static final Window EMPTY = new Window(Map.of());
        private final Map<March, Set<WorldChunk>> byMarch;
        private final Set<WorldChunk> chunks;

        private Window(Map<March, Set<WorldChunk>> byMarch) {
            Map<March, Set<WorldChunk>> copy = new HashMap<>();
            Set<WorldChunk> union = new HashSet<>();
            byMarch.forEach((march, owned) -> {
                if (!owned.isEmpty()) {
                    copy.put(march, Set.copyOf(owned));
                    union.addAll(owned);
                }
            });
            this.byMarch = Map.copyOf(copy);
            this.chunks = Set.copyOf(union);
        }

        public static Window empty() { return EMPTY; }
        public Map<March, Set<WorldChunk>> byMarch() { return byMarch; }
        public Set<WorldChunk> chunks() { return chunks; }
    }

    /** Desired can differ from next on WAIT. READY means planned, not loaded or ticking. */
    public record Plan(Outcome outcome, Window desired, Window next,
                       Set<WorldChunk> acquire, Set<WorldChunk> release) {}

    /**
     * Complete snapshot of active marches and deduplicated occupied chunks, with no route data.
     * Omitted/empty means intentionally no participants; do not omit a march because observations are missing.
     * Availability must be a stable, read-only snapshot lookup, not a world query. Pass the server config's
     * mode. Use next as previous only once the adapter has reconciled the delta; it is not an acknowledgement.
     */
    public static Plan plan(Window previous, Map<March, Set<Chunk>> occupied, Mode mode,
                            Function<WorldChunk, Availability> availability, Budget budget) {
        Objects.requireNonNull(mode);
        if (mode == Mode.PLAYERS_ONLY) {
            return result(Outcome.PLAYERS_ONLY, previous, Window.empty(), Window.empty());
        }

        Map<WorldChunk, Availability> observed = new HashMap<>();
        Function<WorldChunk, Availability> observe = chunk -> observed.computeIfAbsent(chunk,
                key -> Objects.requireNonNull(availability.apply(key), "missing availability"));
        Map<March, Set<WorldChunk>> requested = new HashMap<>();
        boolean unavailable = false;
        for (var entry : occupied.entrySet()) {
            March march = entry.getKey();
            Set<WorldChunk> window = new HashSet<>();
            for (Chunk center : entry.getValue()) {
                for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                    for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                        Chunk chunk = new Chunk(Math.addExact(center.x(), dx), Math.addExact(center.z(), dz));
                        WorldChunk key = new WorldChunk(march.dimension(), chunk);
                        Availability status = observe.apply(key);
                        if (status != Availability.PLAYER_TICKING) window.add(key);
                        if (status == Availability.UNAVAILABLE) unavailable = true;
                    }
                }
            }
            if (!window.isEmpty()) requested.put(march, window);
        }

        Window desired = new Window(requested);
        Set<WorldChunk> acquire = minus(desired.chunks, previous.chunks);
        // A continuing march cannot drop its tail to make room for an unready front.
        boolean overBudget = !acquire.isEmpty() && (acquire.size() > budget.maxAcquire()
                || (long) previous.chunks.size() + acquire.size() > budget.maxHeld());
        if (!unavailable && !overBudget) {
            return new Plan(Outcome.READY, desired, desired, acquire, minus(previous.chunks, desired.chunks));
        }

        // While waiting, retain active marches' old windows and transfer any already held overlap.
        // A cancelled march's exclusive requests must not survive another march's wait.
        Map<March, Set<WorldChunk>> retained = new HashMap<>();
        previous.byMarch.forEach((march, chunks) -> {
            Set<Chunk> centers = occupied.get(march);
            if (centers != null && !centers.isEmpty()) {
                for (WorldChunk chunk : chunks) {
                    if (observe.apply(chunk) != Availability.PLAYER_TICKING) {
                        retained.computeIfAbsent(march, key -> new HashSet<>()).add(chunk);
                    }
                }
            }
        });
        desired.byMarch.forEach((march, chunks) -> {
            for (WorldChunk chunk : chunks) {
                if (previous.chunks.contains(chunk)) {
                    retained.computeIfAbsent(march, key -> new HashSet<>()).add(chunk);
                }
            }
        });
        return result(unavailable ? Outcome.WAIT_UNAVAILABLE : Outcome.WAIT_BUDGET,
                previous, desired, new Window(retained));
    }

    private static Plan result(Outcome outcome, Window previous, Window desired, Window next) {
        return new Plan(outcome, desired, next, minus(next.chunks, previous.chunks), minus(previous.chunks, next.chunks));
    }

    private static Set<WorldChunk> minus(Set<WorldChunk> left, Set<WorldChunk> right) {
        Set<WorldChunk> delta = new HashSet<>();
        for (WorldChunk chunk : left) if (!right.contains(chunk)) delta.add(chunk);
        return Set.copyOf(delta);
    }
}
