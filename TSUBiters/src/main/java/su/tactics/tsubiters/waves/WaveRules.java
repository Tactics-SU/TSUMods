package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import su.tactics.tsubiters.route.FlatGroupRoute.Cell;

/** Shared schedule. The flat control and the incremental surface survey have separate limits. */
final class WaveRules {
    static final int MAX_WAVES = 8, MAX_SIZE = 200, DEFAULT_SIZE = 10, MAX_TOTAL = 200;
    static final int MAX_ACTIVE_MOBS = 200, MAX_ACTIVE_WAVES = 2;
    private static final int FLAT_MAX_SIZE = 50, FLAT_MAX_TOTAL = 64, FLAT_MAX_ACTIVE_MOBS = 50;
    static final int MIN_INTERVAL = 20, MAX_INTERVAL = 1200, WAVE_TIMEOUT = 1600;
    static final int SURFACE_RANGE = 512, SURFACE_PAD = 16, SURFACE_TIMEOUT = 12000;
    static final int BASELINE = 100, MAX_TICKS = MAX_WAVES * MAX_INTERVAL + SURFACE_TIMEOUT + 2 * BASELINE + 8;
    static final int RANGE = 112, MAP_PAD = 8, MAP_BUDGET = 8192, MAX_LEG = 6;
    static final int MAX_TICKETS = 24, ADDS_PER_TICK = 6, SEARCHES_PER_TICK = 3;
    static final int MAX_REBUILDS = 3, REBUILD_COOLDOWN = 40, STUCK_TICKS = 50;
    static final double TAIL_GAP = 10.5, ARRIVAL_RADIUS = 2.0;

    private WaveRules() {}

    static int interval(String text) {
        if (!text.matches("[0-9]{1,6}[tsm]?")) throw new IllegalArgumentException("interval: 20..1200 ticks, e.g. 20s, 1m (no suffix = ticks)");
        char suffix = text.charAt(text.length() - 1);
        int scale = switch (suffix) { case 'm' -> 1200; case 's' -> 20; default -> 1; };
        int end = Character.isLetter(suffix) ? text.length() - 1 : text.length();
        long ticks = (long) Integer.parseInt(text.substring(0, end)) * scale;
        if (ticks < MIN_INTERVAL || ticks > MAX_INTERVAL) throw new IllegalArgumentException("interval must be 20..1200 server ticks");
        return (int) ticks;
    }

    record Box(int x, int z, int width, int depth) {
        static Box between(Cell a, Cell b) {
            long dx = Math.abs((long) a.x() - b.x()), dz = Math.abs((long) a.z() - b.z());
            if (Math.max(dx, dz) > RANGE || Math.max(dx, dz) < 6
                    || (dx + 2 * MAP_PAD + 1) * (dz + 2 * MAP_PAD + 1) > MAP_BUDGET)
                throw new IllegalArgumentException("flat corridor must span 6..112 blocks (longest axis) and fit 8192 columns including ±8 margin");
            return new Box(Math.min(a.x(), b.x()) - MAP_PAD, Math.min(a.z(), b.z()) - MAP_PAD,
                    (int) dx + 2 * MAP_PAD + 1, (int) dz + 2 * MAP_PAD + 1);
        }
        /** Bounds for live checks, NOT a request to read every column of this rectangle. */
        static Box surface(Cell a, Cell b) {
            long dx = Math.abs((long) a.x() - b.x()), dz = Math.abs((long) a.z() - b.z());
            if (Math.max(dx, dz) > SURFACE_RANGE || Math.max(dx, dz) < 6)
                throw new IllegalArgumentException("surface corridor must span 6..512 blocks (longest axis)");
            int margin = SURFACE_PAD;
            return new Box(Math.min(a.x(), b.x()) - margin, Math.min(a.z(), b.z()) - margin,
                    (int) dx + 2 * margin + 1, (int) dz + 2 * margin + 1);
        }
        boolean contains(int px, int pz) { return px >= x && pz >= z && px - x < width && pz - z < depth; }
    }

    /** A blocked lane must be able to request native recovery immediately, even in the last row. */
    static boolean inReachOfFirstLeg(net.minecraft.world.phys.Vec3 seat, net.minecraft.core.BlockPos goal, double range) {
        return seat.distanceToSqr(net.minecraft.world.phys.Vec3.atBottomCenterOf(goal)) <= range * range;
    }

    /** Local seats 2 blocks centre-to-centre; nearest seats deterministically first. */
    static List<Cell> seats(Cell source) { return seats(source, false); }

    static List<Cell> seats(Cell source, boolean wide) {
        int radius = wide ? 8 : 4;
        var seats = new ArrayList<Cell>();
        for (int x = -radius; x <= radius; x += 2) for (int z = -radius; z <= radius; z += 2) seats.add(new Cell(x, z));
        seats.sort(Comparator.comparingInt(c -> c.x() * c.x() + c.z() * c.z()));
        return seats.stream().map(c -> new Cell(source.x() + c.x(), source.z() + c.z())).toList();
    }

    /** Prefer the usual 2-block spacing. Try unused centres inside the very same footprint afterwards. */
    static List<Cell> mixedSeats(Cell source) {
        var ordered = new java.util.LinkedHashSet<>(seats(source,true));
        ordered.addAll(denseSeats(source));
        return List.copyOf(ordered);
    }

    /** Dense SMALL seats stay on integer cells. Prefer a compact occupied window, then near seats within each chunk. */
    static List<Cell> spawnSeats(Cell source, boolean surface, int size) {
        if (!surface || size <= FLAT_MAX_SIZE) return seats(source, surface || size > 12);
        return denseSeats(source);
    }

    private static List<Cell> denseSeats(Cell source) {
        var seats = new ArrayList<Cell>();
        for (int dx = -8; dx <= 8; dx++) for (int dz = -8; dz <= 8; dz++)
            seats.add(new Cell(source.x() + dx, source.z() + dz));
        seats.sort(Comparator.comparingInt((Cell c) -> {
                    int dx = distanceToChunk(source.x(), c.x()), dz = distanceToChunk(source.z(), c.z());
                    return dx * dx + dz * dz;
                }).thenComparingInt(c -> c.x() >> 4).thenComparingInt(c -> c.z() >> 4)
                .thenComparingInt(c -> {
                    int dx = c.x() - source.x(), dz = c.z() - source.z();
                    return dx * dx + dz * dz;
                }));
        return List.copyOf(seats);
    }

    private static int distanceToChunk(int source, int seat) {
        int chunkStart = seat & ~15;
        return source - Math.clamp(source, chunkStart, chunkStart + 15);
    }

    static int maxActiveMobs(boolean surface) { return surface ? MAX_ACTIVE_MOBS : FLAT_MAX_ACTIVE_MOBS; }

    static boolean canSpawn(int activeWaves, int activeMobs, int size, boolean surface) {
        return activeWaves < MAX_ACTIVE_WAVES && activeMobs <= maxActiveMobs(surface) - size;
    }

    static final class Schedule {
        final int count, interval;
        final long first;
        private int issued;
        private boolean stopped;
        Schedule(int count, int size, int interval, long first) {
            this(count, size, interval, first, false);
        }
        Schedule(int count, int size, int interval, long first, boolean surface) {
            int maxSize = surface ? MAX_SIZE : FLAT_MAX_SIZE, maxTotal = surface ? MAX_TOTAL : FLAT_MAX_TOTAL;
            if (count < 1 || count > MAX_WAVES || size < 1 || size > maxSize || count * size > maxTotal
                    || interval < MIN_INTERVAL || interval > MAX_INTERVAL)
                throw new IllegalArgumentException("series limits: 1.." + MAX_WAVES + " waves, 1.." + maxSize
                        + " each, at most " + maxTotal + " total");
            this.count = count;
            this.interval = interval;
            this.first = first;
        }
        int due(long tick) {
            if (!pending() || tick < next()) return 0;
            return ++issued;
        }
        long next() { return first + (long) issued * interval; }
        boolean pending() { return !stopped && issued < count; }
        int stop() { int left = pending() ? count - issued : 0; stopped = true; return left; }
    }

    static double distance(Cell a, Cell b) { return Math.abs(a.x() - b.x()) + Math.abs(a.z() - b.z()); }
    static double projection(Cell a, Cell b, double x, double z) {
        double dx = b.x() - a.x(), dz = b.z() - a.z();
        double length = Math.hypot(dx, dz);
        return length == 0 ? 0 : Math.clamp(((x - a.x() - .5) * dx + (z - a.z() - .5) * dz) / length, 0, length);
    }
}
