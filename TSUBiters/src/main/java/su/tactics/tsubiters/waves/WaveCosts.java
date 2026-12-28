package su.tactics.tsubiters.waves;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Nanosecond timings at the mod's call sites, not a profile of the global physics engine. */
final class WaveCosts {
    enum Check {
        PATH_FINDER("pathFinderNs"), NEW_PATH("newPathPassabilityNs"), REMAINING_PATH("remainingPathPassabilityNs"),
        ARRIVAL("arrivalPassabilityNs"), SPAWN_SEAT("spawnSeatPassabilityNs"), SPAWN_NO_COLLISION("spawnWorldNoCollisionNs"),
        SPAWN_ENTITY_OVERLAP("spawnEntityOverlapLookupNs"), SPAWN_CANDIDATE_AABB("spawnCandidateAabbCheckNs");
        final String field;
        Check(String field) { this.field = field; }
    }

    private final EnumMap<Check, WaveMetrics.Durations> costs = new EnumMap<>(Check.class);
    WaveCosts() {
        for (Check check : Check.values()) costs.put(check, new WaveMetrics.Durations());
    }
    WaveMetrics.Durations get(Check check) { return costs.get(check); }
    void add(Check check, long nanos) { get(check).add(nanos); }
    void include(WaveCosts other) { costs.forEach((key, timing) -> timing.include(other.get(key))); }
    Map<String, Object> summary() {
        var out = new LinkedHashMap<String, Object>();
        costs.forEach((key, timing) -> out.put(key.field, timing.summary()));
        return out;
    }
}
