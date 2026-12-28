package su.tactics.tsubiters.route;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Bounded group routing on one floor. No world, loaded chunks, mob or native Path references. */
public final class FlatGroupRoute {
    private static final int MAX_CELLS = 8192;
    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 1, -1};

    private FlatGroupRoute() {}

    public record Cell(int x, int z) {}
    public enum Status { FOUND, CLOSED, UNKNOWN, BUDGET }
    public record Result(Status status, int visited, List<Cell> points) {
        public Result { points = List.copyOf(points); }
    }

    /** Each column is '.' (proven clear body space above stable support), '#' (blocked), '?' (not known).
     * Rows run in increasing Z, bytes within a row in increasing X. Outside the finite search box is closed. */
    public record Snapshot(int x, int z, List<String> rows) {
        public Snapshot {
            rows = List.copyOf(rows);
            if (rows.isEmpty() || rows.getFirst().isEmpty() || (long)rows.size() * rows.getFirst().length() > MAX_CELLS)
                throw new IllegalArgumentException("snapshot size");
            Math.addExact(x, rows.getFirst().length());
            Math.addExact(z, rows.size());
            for (String row : rows) if (row.length() != rows.getFirst().length()
                    || row.chars().anyMatch(c -> c != '.' && c != '#' && c != '?'))
                throw new IllegalArgumentException("snapshot row");
        }
        public int width() { return rows.getFirst().length(); }
        public int depth() { return rows.size(); }

        public Status clearance(Cell point, int radius) { return area(index(point), radius); }
        private int index(Cell p) {
            long dx = (long)p.x - x, dz = (long)p.z - z;
            return dx < 0 || dx >= width() || dz < 0 || dz >= rows.size() ? -1 : (int)(dz * width() + dx);
        }
        private Cell cell(int index) { return new Cell(x + index % width(), z + index / width()); }

        private Status area(int index, int clearance) {
            if (index < 0) return Status.CLOSED;
            int cx = index % width(), cz = index / width();
            if (cx < clearance || cx + clearance >= width() || cz < clearance || cz + clearance >= rows.size())
                return Status.CLOSED;
            boolean unknown = false;
            for (int j = cz - clearance; j <= cz + clearance; j++) for (int i = cx - clearance; i <= cx + clearance; i++) {
                char c = rows.get(j).charAt(i);
                if (c == '#') return Status.CLOSED;
                unknown |= c == '?';
            }
            return unknown ? Status.UNKNOWN : Status.FOUND;
        }
    }

    /** Optional counts of the original endpoint/neighbor tests, never a second search. */
    public static final class Audit {
        private Status source, goal;
        private final int[] neighbors = new int[Status.values().length];
        public Status source() { return source; }
        public Status goal() { return goal; }
        public int neighborChecks(Status status) { return neighbors[status.ordinal()]; }
    }

    /** Step by cardinal edges only. Their swept squares are covered by the two adjacent node squares.
     * Return only a complete route; UNKNOWN means a missing observation could affect a failed search. */
    public static Result search(Snapshot map, Cell a, Cell b, int clearance, int visitLimit, int maxLeg) {
        return search(map, a, b, clearance, visitLimit, maxLeg, null);
    }

    public static Result search(Snapshot map, Cell a, Cell b, int clearance, int visitLimit, int maxLeg, Audit audit) {
        if (clearance < 0 || clearance > MAX_CELLS || visitLimit < 0 || maxLeg < 1)
            throw new IllegalArgumentException("route limits");
        int start = map.index(a), end = map.index(b);
        Status sa = map.area(start, clearance), sb = map.area(end, clearance);
        if (audit != null) { audit.source = sa; audit.goal = sb; }
        if (sa == Status.CLOSED || sb == Status.CLOSED) return fail(Status.CLOSED, 0);
        if (sa == Status.UNKNOWN || sb == Status.UNKNOWN) return fail(Status.UNKNOWN, 0);
        int total = map.width() * map.rows.size();
        int[] parent = new int[total], queue = new int[total];
        Arrays.fill(parent, -1);
        parent[start] = start;
        queue[0] = start;
        int read = 0, write = 1;
        boolean unknown = false;
        while (read < write) {
            if (read == visitLimit) return fail(Status.BUDGET, read);
            int i = queue[read++];
            if (i == end) return new Result(Status.FOUND, read, legs(map, parent, start, end, maxLeg));
            int x = i % map.width(), z = i / map.width();
            for (int d = 0; d < DX.length; d++) {
                int nx = x + DX[d], nz = z + DZ[d];
                if (nx < 0 || nx >= map.width() || nz < 0 || nz >= map.rows.size()) continue;
                int j = nz * map.width() + nx;
                if (parent[j] != -1) continue;
                Status pass = map.area(j, clearance);
                if (audit != null) audit.neighbors[pass.ordinal()]++;
                unknown |= pass == Status.UNKNOWN;
                if (pass != Status.FOUND) continue;
                parent[j] = i;
                queue[write++] = j;
            }
        }
        return fail(unknown ? Status.UNKNOWN : Status.CLOSED, read);
    }

    private static Result fail(Status status, int visited) { return new Result(status, visited, List.of()); }

    private static List<Cell> legs(Snapshot map, int[] parent, int start, int end, int maxLeg) {
        var line = new ArrayList<Cell>();
        for (int i = end;; i = parent[i]) {
            line.add(map.cell(i));
            if (i == start) break;
        }
        Collections.reverse(line);
        return waypoints(line, maxLeg);
    }

    /** Compress a verified unit-cardinal line without cutting corners. */
    public static List<Cell> waypoints(List<Cell> line, int maxLeg) {
        var points = new ArrayList<Cell>();
        points.add(line.getFirst());
        for (int i = 1; i < line.size();) {
            Cell p = line.get(i - 1), q = line.get(i);
            int dx = q.x - p.x, dz = q.z - p.z, j = i + 1;
            while (j < line.size() && line.get(j).x - line.get(j - 1).x == dx
                    && line.get(j).z - line.get(j - 1).z == dz) j++;
            int run = j - i, pieces = 1 + (run - 1) / maxLeg;
            // Balance the chunks of a straight run rather than leaving a 1-cell final leg unnecessarily.
            for (int k = 1; k <= pieces; k++) points.add(line.get(i - 1 + run * k / pieces));
            i = j;
        }
        return List.copyOf(points);
    }
}
