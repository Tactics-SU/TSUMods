package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.HordeMarchChunks.Chunk;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;

/** The actual flat-path predicate. Access injects the source of already permitted observations, not the predicate. */
final class LocalSweep<C, S> {
    private static final int AIR_LAYERS = 2;
    // A voxel must overlap the footprint by more than this on both axes at the same t.
    static final double CONTACT_EPS = 1e-6;
    private static final int MAX_COLUMNS = 48;
    static final int MAX_NODES = 32;

    interface Access<C, S> {
        C full(int x, int z);
        boolean ticking(BlockPos pos);
        boolean insideBorder(BlockPos pos);
        boolean insideSweepBorder(double minX, double minZ, double maxX, double maxZ);
        S state(C chunk, BlockPos pos);
        boolean support(S state);
        boolean air(S state);
        String describe(S state);
    }

    interface Steps {
        Vec3 at(int index);
    }

    private final WaveRules.Box bounds;
    private final int y;
    private final Access<C, S> world;

    LocalSweep(WaveRules.Box bounds, int y, Access<C, S> world) {
        this.bounds = bounds; this.y = y; this.world = world;
    }

    record Plan(Check check, int targetIndex, BlockPos obstruction) {
        Plan(Check check, int targetIndex) { this(check, targetIndex, null); }
        static Plan refuse(Check check) { return new Plan(check, -1); }
    }

    Plan remaining(double half, double height, Vec3 position, int index, int n, Steps steps, Set<Chunk> allowed,
                   boolean moving, Audit audit) {
        if (index < 0 || index >= n) return Plan.refuse(reject(audit, Check.PATH_CHANGED, "INVALID_CURSOR", null, null, null));
        if (n > MAX_NODES) return Plan.refuse(reject(audit, Check.BUDGET, "NODE_LIMIT", null, null, null));
        var scratch = new BlockPos.MutableBlockPos();
        var chunks = new HashMap<Chunk, C>();
        Vec3 from = position, current = steps.at(index);
        for (int i = index; i < n; i++) {
            Vec3 to = i == index ? current : steps.at(i);
            Check result = span(half, height, from, to, allowed, scratch, chunks, audit, i == index ? -1 : i - 1, i, MAX_COLUMNS);
            if (result != Check.OK) {
                // floor() leaves its scratch position at the actual failed read. Never report a
                // support failure or optional shortcut as an occupied cell on the mandatory path.
                BlockPos obstruction = result == Check.BLOCKED && scratch.getY() >= y ? scratch.immutable() : null;
                return new Plan(result, -1, obstruction);
            }
            from = to;
        }
        // Never promote a shortcut to a prerequisite. Probe only the transition that could be
        // executed THIS tick, from the actual position, after validating the mandatory polyline.
        if (!moving) return new Plan(Check.OK, index);
        if (index == n - 1) {
            // Park/center at the terminal node until the controller's actual leg/arrival test.
            // A native DONE here could trigger a redundant search to the same point.
            if (audit != null) audit.transition("TERMINAL_NODE", index, null, null);
            return new Plan(Check.OK, index);
        }
        double tolerance = 2 * half > .75 ? half : .75 - half;
        if (Math.abs(position.x - current.x) > tolerance || Math.abs(position.z - current.z) > tolerance) {
            if (audit != null) audit.transition("APPROACH_NODE", index, null, null);
            return new Plan(Check.OK, index);
        }
        Vec3 next = steps.at(index + 1);
        var probe = audit == null ? null : new Audit(false);
        // The probe shares the first leg's original 48-column broad-phase allowance.
        // Only an optional denial if that allowance is exhausted; no second search or hold.
        int spare = MAX_COLUMNS - Rect.of(half, position, current).area();
        Check shortcut = span(half, height, position, next, allowed, scratch, chunks, probe, -1, index + 1, spare);
        int target = shortcut == Check.OK ? index + 1 : index;
        if (audit != null) audit.transition(shortcut == Check.OK ? "ADVANCE_NEXT" : "FOLLOW_CURRENT", target, shortcut, probe);
        return new Plan(Check.OK, target);
    }

    Check arrival(double half, double height, Vec3 from, Vec3 target, Set<Chunk> nearby, Audit audit) {
        var feet = new Vec3(target.x, y, target.z);
        return span(half, height, from, feet, nearby, new BlockPos.MutableBlockPos(), new HashMap<>(), audit, -1, -1, MAX_COLUMNS);
    }

    private record Rect(int x0, int z0, int x1, int z1) {
        static Rect of(double half, Vec3 a, Vec3 b) {
            return new Rect((int) Math.floor(Math.min(a.x, b.x) - half + CONTACT_EPS),
                    (int) Math.floor(Math.min(a.z, b.z) - half + CONTACT_EPS),
                    (int) Math.ceil(Math.max(a.x, b.x) + half - CONTACT_EPS),
                    (int) Math.ceil(Math.max(a.z, b.z) + half - CONTACT_EPS));
        }
        int area() { return (int) Math.min(Integer.MAX_VALUE, ((long) x1 - x0) * ((long) z1 - z0)); }
    }

    // Segment clipped against the OPEN Minkowski rectangle of one unit voxel. A degenerate
    // contact interval is not a hit; a stationary footprint strictly inside a column is a hit.
    static boolean overlaps(Vec3 from, Vec3 to, double half, int x, int z) {
        double lo = CONTACT_EPS - half, hi = 1 + half - CONTACT_EPS;
        double ax = from.x - x, az = from.z - z, dx = to.x - from.x, dz = to.z - from.z;
        double enter = 0, leave = 1;
        if (dx == 0) {
            if (ax <= lo || ax >= hi) return false;
        } else {
            double u = (lo - ax) / dx, v = (hi - ax) / dx;
            enter = Math.max(enter, Math.min(u, v)); leave = Math.min(leave, Math.max(u, v));
        }
        if (dz == 0) {
            if (az <= lo || az >= hi) return false;
        } else {
            double u = (lo - az) / dz, v = (hi - az) / dz;
            enter = Math.max(enter, Math.min(u, v)); leave = Math.min(leave, Math.max(u, v));
        }
        return enter < leave;
    }

    private Check span(double half, double height, Vec3 from, Vec3 to, Set<Chunk> allowed,
                       BlockPos.MutableBlockPos scratch, Map<Chunk, C> chunks, Audit audit, int fromIndex, int toIndex, int limit) {
        if (audit != null) audit.begin(half, from, to, fromIndex, toIndex);
        if (!(from.y >= y - CONTACT_EPS && from.y - y <= .40 && to.y == y && height > 0
                && Math.max(from.y, to.y) - y + height <= AIR_LAYERS))
            return reject(audit, Check.HEIGHT, "FLAT_Y_OR_BODY_HEIGHT", null, null, null);
        if (!(half > CONTACT_EPS) || !Double.isFinite(half) || !Double.isFinite(from.x) || !Double.isFinite(from.z)
                || !Double.isFinite(to.x) || !Double.isFinite(to.z))
            return reject(audit, Check.BUDGET, "INVALID_FOOTPRINT", null, null, null);
        var rect = Rect.of(half, from, to);
        if (audit != null) audit.rectangle(rect.x0, rect.z0, rect.x1, rect.z1, y);
        if ((long) rect.x1 - rect.x0 > limit || (long) rect.z1 - rect.z0 > limit || rect.area() > limit)
            return reject(audit, Check.BUDGET, "COLUMN_LIMIT", null, null, null);
        if (!world.insideSweepBorder(Math.min(from.x, to.x) - half, Math.min(from.z, to.z) - half,
                Math.max(from.x, to.x) + half, Math.max(from.z, to.z) + half))
            return reject(audit, Check.BORDER, "WORLD_BORDER_FOOTPRINT", null, null, null);
        for (int z = rect.z0; z < rect.z1; z++) for (int x = rect.x0; x < rect.x1; x++) {
            if (!overlaps(from, to, half, x, z)) continue;
            if (audit != null) audit.columns++;
            if (!bounds.contains(x, z)) return reject(audit, Check.BORDER, "ROUTE_BOX", null, null, scratch.set(x, y, z));
            var key = new Chunk(x >> 4, z >> 4);
            if (!allowed.contains(key)) return reject(audit, Check.WINDOW, null, null, null, scratch.set(x, y, z));
            var c = chunks.get(key);
            if (c == null) {
                c = world.full(key.x(), key.z());
                if (c == null) return reject(audit, Check.UNKNOWN, "CHUNK_NOT_FULL_IN_MEMORY", null, null, scratch.set(x, y, z));
                if (!world.ticking(scratch.set(x, y, z))) return reject(audit, Check.NOT_TICKING, null, null, null, scratch);
                chunks.put(key, c);
            }
            var result = floor(c, x, z, scratch, audit);
            if (result != Check.OK) return result;
        }
        return Check.OK;
    }

    Check floor(C chunk, int x, int z, BlockPos.MutableBlockPos p, Audit audit) {
        if (!world.insideBorder(p.set(x, y, z))) return reject(audit, Check.BORDER, "WORLD_BORDER", null, null, p);
        S support = world.state(chunk, p.set(x, y - 1, z));
        if (audit != null) audit.reads++;
        if (!world.support(support)) return reject(audit, Check.BLOCKED, "SUPPORT", p, support, null);
        for (int i = 0; i < AIR_LAYERS; i++) {
            S state = world.state(chunk, p.set(x, y + i, z));
            if (audit != null) audit.reads++;
            if (!world.air(state)) return reject(audit, Check.BLOCKED, "OCCUPIED", p, state, null);
        }
        return Check.OK;
    }

    private Check reject(Audit audit, Check check, String detail, BlockPos voxel, S state, BlockPos testAt) {
        if (audit != null) {
            boolean blocked = check == Check.BLOCKED;
            String condition = blocked ? detail : check.name();
            long now = System.nanoTime();
            audit.fail(condition, blocked ? null : detail, voxel, state == null ? null : world.describe(state), testAt);
            audit.captureNs += System.nanoTime() - now;
        }
        return check;
    }

    /** Local recorder: current attempt only. Without detail, keep exactly the last entered span, including on failure. */
    static final class Audit {
        private final List<Map<String, Object>> earlier;
        private Vec3 from, to;
        private double halfWidth;
        private int fromIndex, toIndex, x0, z0, x1, z1, y;
        private boolean rectangle;
        private int spans, columns, reads;
        private Map<String, Object> failure = WaveMetrics.NOT_APPLICABLE;
        private Map<String, Object> transition = WaveMetrics.NOT_APPLICABLE;
        long captureNs;

        Audit(boolean detail) { earlier = detail ? new ArrayList<>() : null; }
        void begin(double halfWidth, Vec3 from, Vec3 to, int fromIndex, int toIndex) {
            if (earlier != null && spans > 0) {
                long now = System.nanoTime();
                earlier.add(lastSpan());
                captureNs += System.nanoTime() - now;
            }
            this.from = from; this.to = to; this.halfWidth = halfWidth;
            this.fromIndex = fromIndex; this.toIndex = toIndex;
            spans++; rectangle = false; columns = reads = 0;
        }
        void rectangle(int x0, int z0, int x1, int z1, int y) {
            this.x0 = x0; this.z0 = z0; this.x1 = x1; this.z1 = z1; this.y = y;
            rectangle = true;
        }
        void fail(String condition, String detail, BlockPos voxel, String state, BlockPos testAt) {
            failure = Map.of("condition", condition, "detail", detail == null ? WaveMetrics.NOT_APPLICABLE : detail,
                    "block_pos", voxel == null ? WaveMetrics.NOT_APPLICABLE : LocalSweep.xyz(voxel),
                    "block_state", state == null ? WaveMetrics.NOT_APPLICABLE : state,
                    "test_at", testAt == null ? WaveMetrics.NOT_APPLICABLE : LocalSweep.xyz(testAt));
        }
        void transition(String action, int index, Check shortcut, Audit probe) {
            long now = System.nanoTime();
            transition = Map.of("action", action, "authorized_index", index,
                    "shortcut_result", shortcut == null ? WaveMetrics.NOT_APPLICABLE : shortcut.name(),
                    "shortcut_span", probe == null ? WaveMetrics.NOT_APPLICABLE : probe.last(),
                    "shortcut_failure", probe == null ? WaveMetrics.NOT_APPLICABLE : probe.failure());
            captureNs += System.nanoTime() - now + (probe == null ? 0 : probe.captureNs);
        }
        Map<String, Object> transition() { return transition; }
        Map<String, Object> failure() { return failure; }
        int checked() { return spans; }
        Object last() { return spans == 0 ? WaveMetrics.NOT_APPLICABLE : lastSpan(); }
        Object spans() {
            if (earlier == null) return WaveMetrics.NOT_OBSERVED;
            if (spans == 0) return List.of();
            var all = new ArrayList<>(earlier);
            all.add(lastSpan());
            return List.copyOf(all);
        }
        private Map<String, Object> lastSpan() {
            return Map.ofEntries(Map.entry("from", xyz(from)), Map.entry("to", xyz(to)),
                    Map.entry("geometry", "SWEPT_AABB_XZ"), Map.entry("contact_epsilon", CONTACT_EPS),
                    Map.entry("half_width", halfWidth), Map.entry("indices", List.of(fromIndex < 0 ? WaveMetrics.NOT_APPLICABLE : fromIndex,
                            toIndex < 0 ? WaveMetrics.NOT_APPLICABLE : toIndex)),
                    Map.entry("column_rect_xz", rectangle ? List.of(x0, z0, x1, z1) : WaveMetrics.NOT_APPLICABLE),
                    Map.entry("tested_y", rectangle ? List.of(y - 1, y, y + 1) : WaveMetrics.NOT_APPLICABLE),
                    Map.entry("columns_entered", columns), Map.entry("block_reads", reads));
        }
    }

    static List<Double> xyz(Vec3 v) { return List.of(v.x, v.y, v.z); }
    static List<Integer> xyz(BlockPos p) { return List.of(p.getX(), p.getY(), p.getZ()); }
}
