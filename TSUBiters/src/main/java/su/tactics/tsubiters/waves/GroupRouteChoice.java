package su.tactics.tsubiters.waves;

import java.util.List;
import java.util.Map;
import su.tactics.tsubiters.NavigationConfig.GroupRoutePlanner;
import su.tactics.tsubiters.route.FlatGroupRoute;
import su.tactics.tsubiters.route.FlatGroupRoute.Cell;
import su.tactics.tsubiters.route.FlatGroupRoute.Snapshot;

/** Selection policy for one group attempt; neither planner acquires a chunk or supplies a local Path. */
final class GroupRouteChoice {
    enum Engine { TSU, MINECRAFT }

    record Attempt(Engine engine, String status, String reason, int budget, int visited, long ns, List<Cell> points,
                   NativeGroupRoute.Result nativeResult) {
        boolean found() { return "FOUND".equals(status); }

        Map<String, Object> evidence(int y) {
            var detail = new java.util.LinkedHashMap<String, Object>(Map.of("engine", engine.name(), "status", status,
                    "reason", reason, "visit_limit", budget, "visited_nodes", visited, "search_ns", ns));
            if (nativeResult != null) {
                var end = nativeResult.end();
                detail.put("finder_ran", nativeResult.finderRan());
                detail.put("can_reach", nativeResult.finderRan() ? nativeResult.canReach() : WaveMetrics.NOT_APPLICABLE);
                detail.put("unknown_frontier", nativeResult.unknownFrontier());
                detail.put("candidate_end", end == null ? WaveMetrics.NOT_APPLICABLE : List.of(end.x(), y, end.z()));
                detail.put("candidate_nodes", nativeResult.nodes());
            }
            return Map.copyOf(detail);
        }
    }

    record Choice(Attempt primary, Attempt fallback) {
        Attempt last() { return fallback == null ? primary : fallback; }
        int visited() { return primary.visited() + (fallback == null ? 0 : fallback.visited()); }
    }

    private GroupRouteChoice() {}

    static Choice plan(GroupRoutePlanner mode, Snapshot map, Cell source, Cell target, int clearance, int budget, int maxLeg,
                       FlatGroupRoute.Audit tsuAudit, NativeGroupRoute.SearchCore nativeSearch) {
        if (mode == GroupRoutePlanner.TSU) return new Choice(tsu(map, source, target, clearance, budget, maxLeg, tsuAudit), null);
        // Leave capacity for an AUTO fallback even when the native frontier is large. Unused native visits
        // are returned to this same attempt, never to the group's separate N2 rebuild/tick budgets.
        int nativeBudget = mode == GroupRoutePlanner.AUTO ? Math.max(1, budget / 2) : budget;
        long start = System.nanoTime();
        var result = NativeGroupRoute.search(map, source, target, clearance, nativeBudget, maxLeg, nativeSearch);
        var primary = new Attempt(Engine.MINECRAFT, result.status(), result.reason(), nativeBudget, result.visited(),
                System.nanoTime() - start, result.points(), result);
        if (mode != GroupRoutePlanner.AUTO || primary.found()) return new Choice(primary, null);
        return new Choice(primary, tsu(map, source, target, clearance, budget - primary.visited(), maxLeg, tsuAudit));
    }

    private static Attempt tsu(Snapshot map, Cell source, Cell target, int clearance, int budget, int maxLeg, FlatGroupRoute.Audit audit) {
        long start = System.nanoTime();
        var result = FlatGroupRoute.search(map, source, target, clearance, budget, maxLeg, audit);
        return new Attempt(Engine.TSU, result.status().name(), result.status().name(), budget, result.visited(),
                System.nanoTime() - start, result.points(), null);
    }
}
