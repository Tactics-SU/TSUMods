package su.tactics.tsuclaimsmap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import xyz.jpenilla.squaremap.api.Point;

/** Contours of one team's occupied cells in one dimension. No probing outside their four neighbors. */
final class ClaimGeometry {
    record Cell(int x, int z) {
        Cell neighbor(Direction direction) {
            long x = (long) this.x + direction.dx;
            long z = (long) this.z + direction.dz;
            return (int) x == x && (int) z == z ? new Cell((int) x, (int) z) : null;
        }

        @Override public int hashCode() {
            // Avoid long probe chains in immutable sets of dense claims (31*x + z overlaps rows).
            return (x * 0x9E3779B9) ^ Integer.rotateLeft(z * 0x85EBCA6B, 16);
        }
    }

    record Outline(List<Point> outer, List<List<Point>> holes) {}

    private record Vertex(long x, long z) {
        Vertex step(Direction direction) { return new Vertex(x + direction.dx, z + direction.dz); }
        Point blockPoint() { return Point.of(16L * x, 16L * z); }
    }

    // In x/z (z increasing down), directions are clockwise and each edge keeps the claim on its right.
    private enum Direction {
        EAST(1, 0), SOUTH(0, 1), WEST(-1, 0), NORTH(0, -1);
        private static final Direction[] DIRECTIONS = values();
        final int dx;
        final int dz;

        Direction(int dx, int dz) { this.dx = dx; this.dz = dz; }
        Direction turn(int quarterTurns) { return DIRECTIONS[(ordinal() + quarterTurns) & 3]; }
        int bit() { return 1 << ordinal(); }
    }

    private static final Comparator<Vertex> VERTEX_ORDER = Comparator.comparingLong(Vertex::x).thenComparingLong(Vertex::z);

    static List<Outline> outlines(Set<Cell> cells) {
        Set<Cell> unseen = new HashSet<>(cells);
        List<Outline> outlines = new ArrayList<>();
        ArrayDeque<Cell> queue = new ArrayDeque<>();
        for (Cell seed : cells) {
            if (!unseen.remove(seed)) continue;
            Map<Vertex, Exits> boundary = new HashMap<>();
            queue.add(seed);
            while (!queue.isEmpty()) {
                Cell cell = queue.removeFirst();
                long x = cell.x;
                long z = cell.z;
                Vertex corner = new Vertex(x, z);
                for (Direction side : Direction.DIRECTIONS) {
                    Cell neighbor = cell.neighbor(side.turn(-1));
                    if (neighbor == null || !cells.contains(neighbor)) {
                        boundary.computeIfAbsent(corner, ignored -> new Exits()).add(side);
                    } else if (unseen.remove(neighbor)) {
                        queue.addLast(neighbor);
                    }
                    corner = corner.step(side);
                }
            }
            outlines.add(outline(boundary));
        }
        return List.copyOf(outlines);
    }

    private static Outline outline(Map<Vertex, Exits> boundary) {
        List<Vertex> outer = null;
        List<List<Vertex>> holes = new ArrayList<>();
        for (var entry : boundary.entrySet()) {
            for (Direction direction : Direction.DIRECTIONS) {
                if ((entry.getValue().remaining & direction.bit()) == 0) continue;
                List<Vertex> ring = trace(boundary, entry.getKey(), direction);
                // Canonical first corner is min x, then min z. An outer ring leaves it east,
                // a hole leaves it south (the occupied side is to the right in both cases).
                if (ring.get(0).z == ring.get(1).z) {
                    if (outer != null) throw new IllegalStateException("Multiple outer rings in a claims component");
                    outer = ring;
                } else {
                    holes.add(ring);
                }
            }
        }
        if (outer == null) throw new IllegalStateException("Missing outer ring in a claims component");
        holes.sort(Comparator.comparing(ring -> ring.getFirst(), VERTEX_ORDER));
        return new Outline(points(outer), holes.stream().map(ClaimGeometry::points).toList());
    }

    private static List<Vertex> trace(Map<Vertex, Exits> boundary, Vertex start, Direction first) {
        Vertex vertex = start;
        Direction direction = first;
        List<Vertex> corners = new ArrayList<>();
        int firstCorner = 0;
        do {
            boundary.get(vertex).consume(direction);
            vertex = vertex.step(direction);
            Direction next = boundary.get(vertex).after(direction);
            if (next != direction) {
                if (corners.isEmpty() || VERTEX_ORDER.compare(vertex, corners.get(firstCorner)) < 0) firstCorner = corners.size();
                corners.add(vertex); // Omit collinear vertices, including one at the trace seed.
            }
            direction = next;
        } while (!vertex.equals(start) || direction != first);
        List<Vertex> result = new ArrayList<>(corners.size());
        result.addAll(corners.subList(firstCorner, corners.size()));
        result.addAll(corners.subList(0, firstCorner));
        return result;
    }

    private static List<Point> points(List<Vertex> ring) {
        return ring.stream().map(Vertex::blockPoint).toList();
    }

    private static final class Exits {
        private int all;
        private int remaining;

        void add(Direction direction) { remaining = all |= direction.bit(); }

        void consume(Direction direction) {
            if ((remaining & direction.bit()) == 0) throw new IllegalStateException("Claims boundary edge used twice");
            remaining &= ~direction.bit();
        }

        Direction after(Direction incoming) {
            // A checkerboard saddle has two exits. Turn left to follow the *same empty
            // quadrant*, rather than splicing the boundary of two voids into a pinched ring.
            // Within one 4-connected claim, diagonally adjacent voids at a saddle cannot
            // also connect by a side path: it would cross the path joining the claim quadrants.
            Direction left = incoming.turn(-1);
            if ((all & left.bit()) != 0) return left;
            if ((all & incoming.bit()) != 0) return incoming;
            Direction right = incoming.turn(1);
            if ((all & right.bit()) != 0) return right;
            throw new IllegalStateException("Open claims boundary");
        }
    }
}
