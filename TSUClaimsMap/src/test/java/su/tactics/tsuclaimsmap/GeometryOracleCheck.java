package su.tactics.tsuclaimsmap;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import su.tactics.tsuclaimsmap.ClaimGeometry.Cell;
import su.tactics.tsuclaimsmap.ClaimGeometry.Outline;
import xyz.jpenilla.squaremap.api.Point;

final class GeometryOracleCheck {
    private record Edge(Cell from, Cell to) {
        static Edge of(Cell a, Cell b) {
            return a.x() < b.x() || (a.x() == b.x() && a.z() < b.z()) ? new Edge(a, b) : new Edge(b, a);
        }
    }

    static void run() {
        checkFixture(0, "##..", "##..", "..##", "..##"); // two components meet only at a corner
        checkFixture(0, "##..", ".##.", "..##");         // staircase, joined by full sides
        checkFixture(1, ".##", "#.#", "###");           // enclosed void touching exterior at a corner
        checkFixture(2, "####", "#.##", "##.#", "####"); // two holes touching each other at a corner
        checkFixture(1, "#####", "#...#", "#.#.#", "#...#", "#####"); // separate component inside a hole
        for (int mask = 0; mask < (1 << 16); mask++) {
            Set<Cell> cells = new HashSet<>();
            for (int bit = 0; bit < 16; bit++) {
                if ((mask & (1 << bit)) != 0) cells.add(new Cell(bit % 4 - 2, bit / 4 - 2));
            }
            check(cells, ClaimGeometry.outlines(cells), -3, -3, 3, 3);
        }
        Random random = new Random(0x020031L);
        for (int run = 0; run < 3_000; run++) {
            int width = random.nextInt(5, 15), height = random.nextInt(5, 15);
            Set<Cell> cells = new HashSet<>();
            double density = 0.1 + random.nextDouble() * 0.85;
            for (int z = 0; z < height; z++) for (int x = 0; x < width; x++) {
                if (random.nextDouble() < density) cells.add(new Cell(x - 7, z - 7));
            }
            check(cells, ClaimGeometry.outlines(cells), -8, -8, width - 6, height - 6);
        }
        System.out.println("PASS: contour grid oracle: five corner/nesting fixtures; all 65,536 4×4 masks; 3,000 seeded grids up to 14×14; exact fill, components, holes, and stroked unit edges");
    }

    private static void checkFixture(int holes, String... rows) {
        Set<Cell> cells = new HashSet<>();
        for (int z = 0; z < rows.length; z++) for (int x = 0; x < rows[z].length(); x++) {
            if (rows[z].charAt(x) == '#') cells.add(new Cell(x - 2, z - 2));
        }
        var outlines = ClaimGeometry.outlines(cells);
        expect(outlines.stream().mapToInt(p -> p.holes().size()).sum() == holes, "wrong number of holes for fixture");
        check(cells, outlines, -3, -3, rows[0].length() - 1, rows.length - 1);
    }

    private static void check(Set<Cell> cells, List<Outline> outlines, int minX, int minZ, int maxX, int maxZ) {
        var expectedComponents = components(cells);
        expect(expectedComponents.size() == outlines.size(), "one polygon per side-connected component");
        for (Outline shape : outlines) {
            Set<Cell> raster = new HashSet<>();
            for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
                // Independent ray crossing at off-edge cell centres, as in even/odd Canvas fill.
                boolean inside = crossesOdd(shape.outer(), x + 0.5, z + 0.5);
                for (List<Point> hole : shape.holes()) inside ^= crossesOdd(hole, x + 0.5, z + 0.5);
                if (inside) raster.add(new Cell(x, z));
            }
            if (!expectedComponents.remove(raster)) {
                throw new AssertionError("wrong raster; claims=" + cells + " got=" + raster + " shape=" + shape);
            }
            Set<Cell> empty = new HashSet<>();
            for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
                Cell cell = new Cell(x, z);
                if (!raster.contains(cell)) empty.add(cell);
            }
            expect(shape.holes().size() == components(empty).size() - 1, "voids must not be joined through a corner");
            Set<Edge> edges = new HashSet<>();
            addRing(edges, shape.outer());
            shape.holes().forEach(hole -> addRing(edges, hole));
            expect(edges.equals(cellPerimeter(raster)), "exact stroke; no seams or shortcuts");
        }
    }

    private static boolean crossesOdd(List<Point> ring, double x, double z) {
        boolean odd = false;
        Point a = ring.getLast();
        for (Point b : ring) {
            double ax = a.x() / 16, az = a.z() / 16, bx = b.x() / 16, bz = b.z() / 16;
            if ((az > z) != (bz > z) && x < (bx - ax) * (z - az) / (bz - az) + ax) odd = !odd;
            a = b;
        }
        return odd;
    }

    private static void addRing(Set<Edge> edges, List<Point> ring) {
        expect(ring.size() >= 4, "orthogonal ring has at least four corners");
        Set<Cell> vertices = new HashSet<>();
        for (int i = 0; i < ring.size(); i++) {
            Cell a = grid(ring.get(i)), b = grid(ring.get((i + 1) % ring.size()));
            Cell c = grid(ring.get((i + 2) % ring.size()));
            int dx = Integer.compare(b.x(), a.x()), dz = Integer.compare(b.z(), a.z());
            expect((dx == 0) != (dz == 0), "nonzero orthogonal segment");
            expect(dx == 0 ? b.x() != c.x() : b.z() != c.z(), "no collinear corners");
            while (!a.equals(b)) {
                Cell next = new Cell(a.x() + dx, a.z() + dz);
                expect(vertices.add(a), "ring self-touches or crosses");
                expect(edges.add(Edge.of(a, next)), "boundary repeats or overlaps an edge");
                a = next;
            }
        }
    }

    private static Cell grid(Point p) {
        expect(p.x() % 16 == 0 && p.z() % 16 == 0, "exact grid vertex");
        return new Cell((int) (p.x() / 16), (int) (p.z() / 16));
    }

    private static Set<Edge> cellPerimeter(Set<Cell> raster) {
        Set<Edge> edges = new HashSet<>();
        for (Cell a : raster) {
            Cell b = new Cell(a.x() + 1, a.z()), c = new Cell(a.x() + 1, a.z() + 1), d = new Cell(a.x(), a.z() + 1);
            for (Edge edge : List.of(Edge.of(a, b), Edge.of(b, c), Edge.of(c, d), Edge.of(d, a))) {
                if (!edges.add(edge)) edges.remove(edge);
            }
        }
        return edges;
    }

    private static Set<Set<Cell>> components(Set<Cell> grid) {
        Set<Cell> remaining = new HashSet<>(grid);
        Set<Set<Cell>> groups = new HashSet<>();
        ArrayDeque<Cell> queue = new ArrayDeque<>();
        for (Cell seed : grid) {
            if (!remaining.remove(seed)) continue;
            Set<Cell> group = new HashSet<>();
            queue.add(seed);
            while (!queue.isEmpty()) {
                Cell a = queue.removeFirst();
                group.add(a);
                for (int offset : new int[]{-1, 1}) {
                    Cell x = new Cell(a.x() + offset, a.z()), z = new Cell(a.x(), a.z() + offset);
                    if (remaining.remove(x)) queue.add(x);
                    if (remaining.remove(z)) queue.add(z);
                }
            }
            groups.add(group);
        }
        return groups;
    }

    private static void expect(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
