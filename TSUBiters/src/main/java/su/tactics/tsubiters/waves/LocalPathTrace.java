package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static su.tactics.tsubiters.waves.WaveMetrics.Kind;
import static su.tactics.tsubiters.waves.WaveMetrics.NOT_APPLICABLE;
import static su.tactics.tsubiters.waves.WaveMetrics.NOT_OBSERVED;

/** Builds path facts from things already available to the deciding server thread. */
final class LocalPathTrace {
    enum Stage { NEW, REMAINING, ARRIVAL }
    record Address(int wave, int slot) {}
    static final int NODE_DETAIL_LIMIT = 192, NEW_ARRIVAL_DETAIL_LIMIT = 2048, ADDRESSED_REMAINING_LIMIT = 384;
    private final WaveMetrics metrics;
    private final Address selection;
    private int newArrivalDetail, addressedRemaining;

    LocalPathTrace(WaveMetrics metrics, Address selection) { this.metrics = metrics; this.selection = selection; }

    LocalSweep.Audit begin(Stage stage, int wave, int slot) {
        if (!metrics.recordingEvents()) return null;
        boolean detail = false;
        if (metrics.full()) {
            if (stage != Stage.REMAINING && newArrivalDetail < NEW_ARRIVAL_DETAIL_LIMIT) {
                newArrivalDetail++; detail = true;
            } else if (stage == Stage.REMAINING && selection != null && selection.wave() == wave && selection.slot() == slot
                    && addressedRemaining < ADDRESSED_REMAINING_LIMIT) {
                addressedRemaining++; detail = true;
            }
        }
        return new LocalSweep.Audit(detail);
    }

    static Map<String, Object> route(long id, int cursor, int points) {
        return Map.of("event_id", id, "segment", points < 2 ? NOT_APPLICABLE : Math.max(0, Math.min(cursor - 1, points - 2)));
    }

    static WaveMetrics.Scope group(int wave, UUID group) { return new WaveMetrics.Scope(wave, group, null); }
    static WaveMetrics.Scope member(int wave, UUID group, UUID member) { return new WaveMetrics.Scope(wave, group, member); }
    static List<Long> causes(long... causes) {
        var result = new ArrayList<Long>(causes.length);
        for (long id : causes) if (id > 0 && !result.contains(id)) result.add(id);
        return List.copyOf(result);
    }

    static Map<String, Object> failure(String condition) {
        return Map.of("condition", condition, "block_pos", NOT_APPLICABLE, "block_state", NOT_APPLICABLE);
    }

    static String changed(Path expected, Path actual, int cursor, int expectedCursor, int revision, int expectedRevision,
                          BlockPos goal, BooleanSupplier sameNodes, int lastIndex) {
        // Same short-circuit order as the A02 active-path guard.
        if (actual != expected) return "REPLACED";
        if (cursor != expectedCursor) return "LEG_CHANGED";
        if (revision != expectedRevision) return "REVISION_CHANGED";
        if (actual.isDone()) return "DONE";
        if (!goal.equals(actual.getTarget())) return "TARGET_CHANGED";
        if (!sameNodes.getAsBoolean()) return "NODES_CHANGED";
        return actual.getNextNodeIndex() < lastIndex ? "INDEX_REWOUND" : null;
    }

    record FinderVerdict(String reason, long elapsedNs) {}
    static FinderVerdict finderVerdict(Path path, BlockPos goal, boolean timed) {
        long start = timed ? System.nanoTime() : 0;
        String reason = path == null ? "NO_PATH" : !path.canReach() ? "PARTIAL_PATH" : path.isDone() ? "PATH_DONE"
                : !goal.equals(path.getTarget()) ? "TARGET_CHANGED" : !goal.equals(path.getNodePos(path.getNodeCount() - 1))
                ? "WRONG_END_NODE" : null;
        return new FinderVerdict(reason, timed ? System.nanoTime() - start : 0);
    }

    long request(long tick, WaveMetrics.Scope scope, Map<String, Object> route, int slot, int cursor,
                 Vec3 position, BlockPos goal, String cause, long causeId) {
        return metrics.event(tick, scope, Kind.PATH_REQUEST, causes(causeId), Map.of("route", route, "slot", slot,
                "start", LocalSweep.xyz(position), "requested_goal", LocalSweep.xyz(goal), "reason", cause, "route_cursor", cursor));
    }

    long search(long tick, WaveMetrics.Scope scope, long request, String result, Path path, long elapsed, long preparation, int accuracy) {
        long start = System.nanoTime();
        var data = new LinkedHashMap<String, Object>();
        data.put("request_id", request); data.put("result", result); data.put("elapsed_ns", elapsed);
        data.put("prepare_ns", preparation); data.put("accuracy", accuracy);
        data.put("actual_goal", path == null ? NOT_APPLICABLE : LocalSweep.xyz(path.getTarget()));
        data.put("end_node", path == null || path.getNodeCount() == 0 ? NOT_APPLICABLE : LocalSweep.xyz(path.getNodePos(path.getNodeCount() - 1)));
        if (path != null) {
            int n = path.getNodeCount();
            data.put("node_count", n); data.put("next_node_index_observed", path.getNextNodeIndex());
            if (metrics.full() && metrics.recordingEvents() && n <= NODE_DETAIL_LIMIT) {
                var nodes = new ArrayList<List<Integer>>(n);
                for (int i = 0; i < n; i++) nodes.add(LocalSweep.xyz(path.getNodePos(i)));
                data.put("nodes", List.copyOf(nodes));
            } else data.put("nodes", NOT_OBSERVED);
        }
        metrics.chargeTrace(System.nanoTime() - start);
        return metrics.search(tick, scope, causes(request), data, path != null);
    }

    long checked(long tick, WaveMetrics.Scope scope, Stage stage, LocalSweep.Audit audit, FlatTerrain.Check verdict,
                 long elapsed, long request, long path, long assignment, Map<String, Object> context, int index, int count) {
        if (audit == null) {
            metrics.countAtLimit(Kind.PATH_CHECK);
            return 0;
        }
        long start = System.nanoTime();
        var data = new LinkedHashMap<>(context);
        data.put("stage", stage); data.put("result", verdict == FlatTerrain.Check.OK ? "PASS" : "FAIL");
        data.put("first_failure", audit.failure()); data.put("elapsed_ns", elapsed);
        data.put("span_count", audit.checked());
        Object spans = audit.spans();
        data.put("spans", spans); data.put("last_span", audit.last());
        data.put("path_geometry", "SWEPT_AABB_XZ");
        data.put("transition", audit.transition());
        data.put("checked_segments", spans instanceof List<?> list
                ? list.stream().map(s -> ((Map<?, ?>) s).get("indices")).toList() : NOT_OBSERVED);
        if (stage == Stage.NEW) { data.put("request_id", request); data.put("path_id", path); }
        if (stage == Stage.REMAINING) data.put("assignment_id", assignment);
        if (stage != Stage.ARRIVAL && index >= 0 && index < count) data.put("node_index", index);
        metrics.chargeTrace(audit.captureNs + System.nanoTime() - start);
        return metrics.event(tick, scope, Kind.PATH_CHECK, causes(request, path, assignment), data);
    }

    static Map<String, Object> box(AABB aabb, float width, float height, Vec3 start) {
        var data = new LinkedHashMap<String, Object>();
        data.put("aabb", List.of(aabb.minX, aabb.minY, aabb.minZ, aabb.maxX, aabb.maxY, aabb.maxZ));
        data.put("body_width", width); data.put("body_height", height); data.put("start", LocalSweep.xyz(start));
        return data;
    }
}
