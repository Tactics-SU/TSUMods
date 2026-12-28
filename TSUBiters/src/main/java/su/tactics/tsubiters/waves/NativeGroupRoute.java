package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.Target;
import su.tactics.tsubiters.route.FlatGroupRoute;
import su.tactics.tsubiters.route.FlatGroupRoute.Cell;
import su.tactics.tsubiters.route.FlatGroupRoute.Snapshot;
import su.tactics.tsubiters.route.FlatGroupRoute.Status;
import su.tactics.tsubiters.waves.mixin.GroupPathFinderInvoker;

/** Minecraft's actual PathFinder search with a detached, deliberately flat node graph. */
final class NativeGroupRoute {
    private static final int[] DX = {1, -1, 0, 0}, DZ = {0, 0, 1, -1};

    /** Test seam bypasses only the Mixin bridge; the same pinned native method is executed. */
    @FunctionalInterface interface SearchCore {
        Path find(PathFinder finder, Node start, Map<Target, BlockPos> targets, float range);
    }

    static final SearchCore MINECRAFT = (finder, start, targets, range) ->
            ((GroupPathFinderInvoker) (Object) finder).tsubiters$findGroupPath(InactiveProfiler.INSTANCE,
                    start, targets, range, 0, 1f);

    record Result(String status, String reason, int visited, boolean finderRan, boolean canReach,
                  boolean unknownFrontier, Cell end, int nodes, List<Cell> points) {}

    private NativeGroupRoute() {}

    static Result search(Snapshot map, Cell source, Cell goal, int clearance, int budget, int maxLeg, SearchCore nativeSearch) {
        Status a = map.clearance(source, clearance), b = map.clearance(goal, clearance);
        if (a == Status.CLOSED || b == Status.CLOSED) return idle("CLOSED", a == Status.CLOSED ? "SOURCE_CLOSED" : "TARGET_CLOSED");
        if (a == Status.UNKNOWN || b == Status.UNKNOWN) return idle("UNKNOWN", a == Status.UNKNOWN ? "SOURCE_UNKNOWN" : "TARGET_UNKNOWN");
        if (budget <= 0) return idle("BUDGET", "NO_VISIT_BUDGET");
        var graph = new Graph(map, source, clearance);
        var target = graph.local(goal);
        // Range is a detached bound on paths in this graph, not the Mob FOLLOW_RANGE.
        // There are at most width*depth distinct cells, so no complete simple path hits this range.
        var finder = new PathFinder(graph, budget);
        Path path = nativeSearch.find(finder, graph.getStart(), Map.of(graph.getTarget(target.getX(), 0, target.getZ()), target),
                map.width() * map.depth() + 1f);
        int visited = graph.visited();
        // .262 stops before pop when ++counter >= maxVisitedNodes. Never give TSU back those popped visits.
        if (visited >= budget) throw new IllegalStateException("native PathFinder exceeded its group visit budget");
        if (path == null) return new Result("NO_PATH", "NULL_PATH", visited, true, false, graph.unknown, null, 0, List.of());
        var end = path.getEndNode();
        Cell endCell = end == null || !graph.contains(end) ? null : graph.world(end);
        String status, reason;
        List<Cell> points = List.of();
        if (!path.canReach()) {
            // Exact budget attribution at equality is ambiguous (the open set may also have emptied).
            status = visited == budget - 1 ? "BUDGET" : graph.unknown ? "UNKNOWN" : "PARTIAL";
            reason = switch (status) {
                case "BUDGET" -> "PARTIAL_AT_VISIT_LIMIT";
                case "UNKNOWN" -> "PARTIAL_WITH_UNKNOWN_FRONTIER";
                default -> "PARTIAL_PATH";
            };
        } else {
            points = complete(graph, path, source, goal, target, maxLeg);
            status = points.isEmpty() ? "INVALID_PATH" : "FOUND";
            reason = points.isEmpty() ? "CANDIDATE_REJECTED" : "EXACT_TARGET";
        }
        return new Result(status, reason, visited, true, path.canReach(), graph.unknown, endCell, path.getNodeCount(), points);
    }

    private static Result idle(String status, String reason) {
        return new Result(status, reason, 0, false, false, false, null, 0, List.of());
    }

    private static List<Cell> complete(Graph g, Path path, Cell source, Cell goal, BlockPos target, int maxLeg) {
        int n = path.getNodeCount();
        if (!target.equals(path.getTarget()) || n < 1 || n > g.nodes.length) return List.of();
        var line = new ArrayList<Cell>(n);
        var seen = new HashSet<Cell>();
        Cell previous = null;
        for (int i = 0; i < n; i++) {
            var node = path.getNode(i);
            if (!g.contains(node)) return List.of();
            var cell = g.world(node);
            if (g.map.clearance(cell, g.clearance) != Status.FOUND || !seen.add(cell)
                    || (previous != null && WaveRules.distance(previous, cell) != 1)) return List.of();
            line.add(cell);
            previous = cell;
        }
        return line.getFirst().equals(source) && line.getLast().equals(goal) ? FlatGroupRoute.waypoints(line, maxLeg) : List.of();
    }

    private static final class Graph extends NodeEvaluator {
        private final Snapshot map;
        private final BlockPos start;
        private final int clearance;
        private final Node[] nodes;
        private final Status[] states;
        private boolean unknown;

        Graph(Snapshot map, Cell source, int clearance) {
            this.map = map;
            this.clearance = clearance;
            start = local(source);
            nodes = new Node[map.width() * map.depth()];
            states = new Status[nodes.length];
        }

        // Normalize to the snapshot. No live world coordinates, Mob, PathfindingContext, cache or chunk handle.
        BlockPos local(Cell p) { return new BlockPos(p.x() - map.x(), 0, p.z() - map.z()); }
        Cell world(Node p) { return new Cell(map.x() + p.x, map.z() + p.z); }
        boolean contains(Node p) { return p.y == 0 && contains(p.x, p.z); }
        private boolean contains(int x, int z) { return x >= 0 && x < map.width() && z >= 0 && z < map.depth(); }

        private Node node(int x, int z) {
            int i = z * map.width() + x;
            if (nodes[i] == null) {
                nodes[i] = new Node(x, 0, z);
                nodes[i].type = PathType.WALKABLE;
            }
            return nodes[i];
        }

        int visited() {
            int count = 0;
            for (Node node : nodes) if (node != null && node.closed) count++;
            return count;
        }

        @Override public Node getStart() { return node(start.getX(), start.getZ()); }
        @Override public Target getTarget(double x, double y, double z) { return new Target((int) x, 0, (int) z); }
        @Override public int getNeighbors(Node[] out, Node from) {
            int count = 0;
            for (int d = 0; d < DX.length; d++) {
                int x = from.x + DX[d], z = from.z + DZ[d];
                if (!contains(x, z)) continue;
                int i = z * map.width() + x;
                if (states[i] == null) states[i] = map.clearance(new Cell(map.x() + x, map.z() + z), clearance);
                if (states[i] == Status.UNKNOWN) unknown = true;
                if (states[i] != Status.FOUND) continue;
                var neighbor = node(x, z);
                if (!neighbor.closed) out[count++] = neighbor;
            }
            return count;
        }

        // Deliberately fail if the public live adapter is accidentally used on this detached graph.
        @Override public void prepare(PathNavigationRegion region, Mob mob) { throw new UnsupportedOperationException("detached group graph"); }
        @Override public PathType getPathTypeOfMob(PathfindingContext context, int x, int y, int z, Mob mob) { throw new UnsupportedOperationException("detached group graph"); }
        @Override public PathType getPathType(PathfindingContext context, int x, int y, int z) { throw new UnsupportedOperationException("detached group graph"); }
    }
}
