package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;

/** Group advisory route over freshly observed surface columns; the local Path is always native. */
final class SurfaceRoute {
    enum Status { FOUND, CLOSED, UNKNOWN, BUDGET }
    record Result(Status status, int visited, List<BlockPos> points) {
        Result { points = List.copyOf(points); }
    }

    private static final int[] DX = {1, -1, 0, 0}, DZ = {0, 0, 1, -1};
    private record Entry(int index, int g, int h) {}

    private SurfaceRoute() {}

    static Result search(SurfaceSweep.Access map, WaveRules.Box bounds, BlockPos start, BlockPos goal,
                         int clearance, int visitLimit, int maxLeg) {
        if (clearance < 0 || clearance > 1 || visitLimit < 0 || visitLimit > WaveRules.MAP_BUDGET || maxLeg < 1)
            throw new IllegalArgumentException("surface route limits");
        if (bounds.width() < 1 || bounds.depth() < 1 || (long) bounds.width() * bounds.depth() > WaveRules.MAP_BUDGET)
            throw new IllegalArgumentException("surface map size");
        if (!bounds.contains(start.getX(), start.getZ()) || !bounds.contains(goal.getX(), goal.getZ())) return fail(Status.CLOSED, 0);
        var a = Vec3.atBottomCenterOf(start);
        var b = Vec3.atBottomCenterOf(goal);
        double half = clearance + .5;
        Check sa = SurfaceSweep.span(map, half, SurfaceSweep.SMALL_HEIGHT, a, a, null, -1, -1);
        Check sb = SurfaceSweep.span(map, half, SurfaceSweep.SMALL_HEIGHT, b, b, null, -1, -1);
        if (sa != Check.OK || sb != Check.OK)
            return fail(missing(sa) || missing(sb) ? Status.UNKNOWN : Status.CLOSED, 0);

        int n = bounds.width() * bounds.depth();
        int source = index(bounds, start.getX(), start.getZ()), target = index(bounds, goal.getX(), goal.getZ());
        int[] cost = new int[n], parents = new int[n], height = new int[n];
        Arrays.fill(cost, Integer.MAX_VALUE);
        byte[] penalties = new byte[n]; // cached only for this survey, zero = not evaluated
        var open = new PriorityQueue<>(Comparator.<Entry>comparingInt(e -> e.g + e.h).thenComparingInt(Entry::h).thenComparingInt(Entry::index));
        cost[source] = 0;
        height[source] = start.getY();
        open.add(new Entry(source, 0, distance(start.getX(), start.getZ(), goal)));
        int visited = 0;
        boolean unknown = false;
        while (!open.isEmpty()) {
            Entry e = open.remove();
            if (cost[e.index] != e.g) continue;
            if (visited == visitLimit) return fail(Status.BUDGET, visited);
            visited++;
            if (e.index == target) return new Result(Status.FOUND, visited, waypoints(bounds, source, target, parents, height, maxLeg));
            BlockPos p = point(bounds, e.index, height);
            for (int d = 0; d < DX.length; d++) {
                int x = p.getX() + DX[d], z = p.getZ() + DZ[d];
                if (!bounds.contains(x, z)) continue;
                var col = map.column(x, z);
                unknown |= missing(col.check());
                if (col.check() != Check.OK || Math.abs(col.y() - p.getY()) > 1) continue;
                int j = index(bounds, x, z), g = e.g + 1 + Math.abs(col.y() - p.getY());
                if (g >= cost[j]) continue;
                if (clearance == 0 && j != target) {
                    if (penalties[j] == 0) penalties[j] = (byte)(1 + crowdCost(map, bounds, x, col.y(), z));
                    g += penalties[j] - 1;
                    if (g >= cost[j]) continue;
                }
                Check pass = map.step(p, new BlockPos(x,col.y(),z), half, SurfaceSweep.SMALL_HEIGHT);
                unknown |= missing(pass);
                if (pass != Check.OK) continue;
                parents[j] = e.index;
                height[j] = col.y();
                cost[j] = g;
                open.add(new Entry(j, g, distance(x, z, goal)));
            }
        }
        return fail(unknown ? Status.UNKNOWN : Status.CLOSED, visited);
    }

    // A one-block body has zero latitude between opposing risers. Prefer an open
    // approach, especially to a pocket, without ever closing a sole narrow pass.
    private static int crowdCost(SurfaceSweep.Access map, WaveRules.Box bounds, int x, int y, int z) {
        int walls = 0, drops = 0;
        for (int i = 0; i < DX.length; i++) {
            int nx = x + DX[i], nz = z + DZ[i];
            if (!bounds.contains(nx, nz)) continue;
            var side = map.column(nx, nz);
            if (side.check() != Check.OK || side.y() > y || side.y() + side.clear() < y + 2) walls++;
            else if (side.y() < y - 1) drops++;
        }
        return walls >= 3 ? 10 : walls == 2 ? 4 : drops > 0 ? 2 : 0;
    }

    private static boolean missing(Check check) { return check == Check.UNKNOWN || check == Check.NOT_TICKING || check == Check.WINDOW; }
    private static Result fail(Status status, int visited) { return new Result(status, visited, List.of()); }
    private static int distance(int x, int z, BlockPos goal) { return Math.abs(x - goal.getX()) + Math.abs(z - goal.getZ()); }
    private static int index(WaveRules.Box b, int x, int z) { return (z - b.z()) * b.width() + x - b.x(); }
    private static BlockPos point(WaveRules.Box b, int i, int[] height) {
        return new BlockPos(b.x() + i % b.width(), height[i], b.z() + i / b.width());
    }

    private static List<BlockPos> waypoints(WaveRules.Box b, int start, int end, int[] parents, int[] height, int maxLeg) {
        var line = new ArrayList<BlockPos>();
        for (int i = end;; i = parents[i]) {
            line.add(point(b, i, height));
            if (i == start) break;
        }
        Collections.reverse(line);
        var points = new ArrayList<BlockPos>();
        points.add(line.getFirst());
        for (int i = 1; i < line.size();) {
            var p = line.get(i - 1);
            var q = line.get(i++);
            if (p.getY() != q.getY()) { points.add(q); continue; }
            int dx = q.getX() - p.getX(), dz = q.getZ() - p.getZ();
            for (int length = 1; i < line.size() && length < maxLeg; i++, length++) {
                var r = line.get(i);
                if (r.getY() != q.getY() || r.getX() - q.getX() != dx || r.getZ() - q.getZ() != dz) break;
                q = r;
            }
            points.add(q);
        }
        return points;
    }
}
