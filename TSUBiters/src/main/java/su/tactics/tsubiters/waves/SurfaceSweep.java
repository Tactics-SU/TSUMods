package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;

/** A bounded proof over one surface, not an instruction to translate or jump the entity. */
final class SurfaceSweep {
    private static final double EPS = LocalSweep.CONTACT_EPS;
    private static final int MAX_COLUMNS = 48;
    static final int HEADROOM = 4;
    static final double SMALL_HEIGHT = 1.03125;

    record Column(Check check, int y, int clear) {
        static Column refuse(Check check) { return new Column(check, 0, 0); }
    }

    interface Access {
        Column column(int x, int z);
        default Check direct(BlockPos from, BlockPos to, double half, double height) {
            return span(this, half, height, Vec3.atBottomCenterOf(from), Vec3.atBottomCenterOf(to), null, -1, -1);
        }
        default Check step(BlockPos from, BlockPos to, double half, double height) {
            return direct(from,to,half,height);
        }
        boolean border(double minX, double minZ, double maxX, double maxZ);
        Check body(double half, double base, double top, Vec3 a, Vec3 b);
        default Check edgeBody(double half, double base, double top, Vec3 a, Vec3 b) { return Check.BLOCKED; }
        default Check marchBody(double half, double base, double top, Vec3 a, Vec3 b) {
            return edgeBody(half, base, top, a, b);
        }
    }

    private record Interval(double start, double end) {}

    private SurfaceSweep() {}

    /** XZ overlap interval of the swept footprint with an open obstacle rectangle. */
    private static Interval clip(double half, double epsilon, Vec3 a, Vec3 b, double x0, double z0, double x1, double z1) {
        double lo = 0, hi = 1;
        double dx = b.x - a.x, dz = b.z - a.z;
        x0 += epsilon - half; z0 += epsilon - half;
        x1 -= epsilon - half; z1 -= epsilon - half;
        if (dx == 0) {
            if (a.x <= x0 || a.x >= x1) return null;
        } else {
            double p = (x0 - a.x) / dx, q = (x1 - a.x) / dx;
            lo = Math.max(lo, Math.min(p, q)); hi = Math.min(hi, Math.max(p, q));
        }
        if (dz == 0) {
            if (a.z <= z0 || a.z >= z1) return null;
        } else {
            double p = (z0 - a.z) / dz, q = (z1 - a.z) / dz;
            lo = Math.max(lo, Math.min(p, q)); hi = Math.min(hi, Math.max(p, q));
        }
        return lo < hi ? new Interval(lo, hi) : null;
    }

    static boolean intersects(double half, double base, double top, Vec3 a, Vec3 b, AABB obstacle) {
        return obstacle.maxY > base + EPS && obstacle.minY < top - EPS
                && clip(half, 2 * EPS, a, b, obstacle.minX, obstacle.minZ, obstacle.maxX, obstacle.maxZ) != null;
    }

    private static boolean contains(double half, Vec3 a, int x, int z) {
        return clip(half, 2 * EPS, a, a, x, z, x + 1, z + 1) != null;
    }

    static Check span(Access world, double half, double height, Vec3 from, Vec3 to, LocalSweep.Audit audit,
                      int fromIndex, int toIndex) {
        return span(world, half, height, from, to, audit, fromIndex, toIndex, false);
    }

    /** A live marcher can straddle the previous stair or a bank. Never use this for
     * spawn, route discovery or native paths: it needs the actual entity collision view. */
    static Check march(Access world, double half, double height, Vec3 from, Vec3 to) {
        return span(world, half, height, from, to, null, -1, -1, true);
    }

    private static Check span(Access world, double half, double height, Vec3 from, Vec3 to,
                              LocalSweep.Audit audit, int fromIndex, int toIndex, boolean march) {
        if (audit != null) audit.begin(half, from, to, fromIndex, toIndex);
        if (!(half > EPS && half <= 2 && height > 0 && height <= HEADROOM - 1)
                || !valid(from) || !valid(to)) return refuse(audit, Check.BUDGET, "INVALID_SURFACE_GEOMETRY", null);
        int a = (int) Math.rint(from.y), b = (int) Math.rint(to.y);
        int low = Math.min(a, b), high = Math.max(a, b);
        if (Math.abs(from.y - a) > EPS || Math.abs(to.y - b) > EPS || high - low > 1)
            return refuse(audit, Check.HEIGHT, "NOT_A_GROUNDED_UNIT_STEP", null);
        double dx = to.x - from.x, dz = to.z - from.z, horizontalSqr = dx * dx + dz * dz;
        if (low != high && (horizontalSqr > 4 || horizontalSqr < EPS * EPS))
            return refuse(audit, Check.HEIGHT, "VERTICAL_LINK_NOT_LOCAL", null);
        double minX = Math.min(from.x, to.x) - half, minZ = Math.min(from.z, to.z) - half;
        double maxX = Math.max(from.x, to.x) + half, maxZ = Math.max(from.z, to.z) + half;
        int x0 = (int) Math.floor(minX + EPS), z0 = (int) Math.floor(minZ + EPS);
        int x1 = (int) Math.ceil(maxX - EPS), z1 = (int) Math.ceil(maxZ - EPS);
        if (((long) x1 - x0) * ((long) z1 - z0) > MAX_COLUMNS)
            return refuse(audit, Check.BUDGET, "SURFACE_COLUMN_LIMIT", null);
        if (!world.border(minX, minZ, maxX, maxZ)) return refuse(audit, Check.BORDER, "SURFACE_FOOTPRINT", null);
        var upper = new ArrayList<Interval>(MAX_COLUMNS);
        var lower = march && low != high ? new ArrayList<Interval>() : null;
        boolean supportedFrom = false, supportedTo = false, overhang = false;
        for (int z = z0; z < z1; z++) for (int x = x0; x < x1; x++) {
            var hit = clip(half, EPS, from, to, x, z, x + 1, z + 1);
            if (hit == null) continue;
            Column col = world.column(x, z);
            // An unsuitable floor is not support. A body above it still has to clear
            // every swept shape and hazard. Missing data is never an overhang.
            if (march && (col.check == Check.BLOCKED || col.check == Check.OK && col.y < high - 1)) {
                overhang = true;
                continue;
            }
            if (col.check != Check.OK) return refuse(audit, col.check, "SURFACE_COLUMN", new BlockPos(x, low, z));
            // Flat follow on a high edge may still overlap the lower ledge by part of the footprint.
            // It must never enter a deeper column, nor lose same-height support anywhere along that link.
            if (col.y < high - 1 || col.y > high)
                return refuse(audit, Check.HEIGHT, "CLIFF_OR_WALL", new BlockPos(x, col.y, z));
            if (col.y + col.clear < high + height - EPS) {
                // The lower approach can leave a low canopy before reaching the riser.
                // Ask the live collision view about the three actual volumes below.
                if (march && col.y <= low) overhang = true;
                else return refuse(audit, Check.BLOCKED, "SURFACE_HEADROOM", new BlockPos(x, col.y + col.clear, z));
            }
            boolean atFrom = contains(half, from, x, z), atTo = contains(half, to, x, z);
            if ((col.y > a && atFrom) || (col.y > b && atTo))
                return refuse(audit, Check.BLOCKED, "ENDPOINT_IN_RISER", new BlockPos(x, col.y - 1, z));
            supportedFrom |= col.y == a && atFrom;
            supportedTo |= col.y == b && atTo;
            if (col.y == high) upper.add(hit);
            else if (lower != null) lower.add(hit);
        }
        if (!supportedFrom || !supportedTo || upper.isEmpty())
            return refuse(audit, Check.HEIGHT, "NO_ENDPOINT_SUPPORT", null);
        upper.sort(Comparator.comparingDouble(Interval::start));
        double begin = upper.getFirst().start, end = upper.getFirst().end;
        for (var hit : upper) {
            if (hit.start > end) return refuse(audit, Check.HEIGHT, "DISCONTINUOUS_UPPER_LEDGE", null);
            end = Math.max(end, hit.end);
        }
        if ((a == high && begin > EPS) || (b == high && end < 1 - EPS))
            return refuse(audit, Check.HEIGHT, "UPPER_LEDGE_NOT_AT_ENDPOINT", null);
        if (low == high) return overhang ? world.marchBody(half, high, high + height, from, to)
                : body(world, half, high, high + height, from, to, audit);

        // The lower span ends just as the footprint hits (or leaves) the riser. Both horizontal
        // sweeps and the entire vertical throat at that boundary must be clear. Gravity is left
        // to Minecraft; this can certify a one-block landing, not an airborne continuation.
        Vec3 join = from.lerp(to, a < b ? begin : end);
        if (overhang) {
            // Upper coverage is already continuous. Require the same below, right up to the riser.
            double covered = a < b ? 0 : end, required = a < b ? begin : 1;
            lower.sort(Comparator.comparingDouble(Interval::start));
            for (var hit : lower) {
                if (hit.start > covered + EPS) break;
                covered = Math.max(covered, hit.end);
            }
            if (covered + EPS < required) return Check.HEIGHT;
            Check c = world.marchBody(half, low, low + height, a < b ? from : join, a < b ? join : to);
            if (c == Check.OK) c = world.marchBody(half, low, high + height, join, join);
            return c == Check.OK ? world.marchBody(half, high, high + height, a < b ? join : from, a < b ? to : join) : c;
        }
        Check check = a < b ? body(world, half, low, low + height, from, join, audit)
                : body(world, half, low, low + height, join, to, audit);
        if (check == Check.OK) check = body(world, half, low, high + height, join, join, audit);
        if (check == Check.OK) check = a < b ? body(world, half, high, high + height, join, to, audit)
                : body(world, half, high, high + height, from, join, audit);
        return check;
    }

    /** DEPLOY only: retreat from a partial overhang into the same known shelf, never acquire a landing. */
    static Vec3 inward(Access world, double half, double height, Vec3 from) {
        if (!(half > EPS && half <= .5 && height > 0 && height <= HEADROOM - 1) || !valid(from)) return null;
        int y = (int) Math.rint(from.y);
        if (Math.abs(from.y - y) > EPS) return null;
        int x = (int) Math.floor(from.x), z = (int) Math.floor(from.z);
        Column support = world.column(x, z);
        if (support.check != Check.OK || support.y != y) return null;
        for (int axis = 0; axis < 2; axis++) {
            double offset = axis == 0 ? x + .5 - from.x : z + .5 - from.z;
            if (Math.abs(offset) <= EPS) continue;
            int dx = axis == 0 ? (int) Math.signum(offset) : 0, dz = axis == 1 ? (int) Math.signum(offset) : 0;
            // Aim slightly beyond the center to keep a useful MOVE for a very small overhang.
            Vec3 to = from.add(dx * (Math.abs(offset) + .125), 0, dz * (Math.abs(offset) + .125));
            // Require at least one more cell inward on this shelf. Don't pin a drifter to an isolated rock.
            Column inside = world.column(x + dx, z + dz);
            if (inside.check != Check.OK || inside.y != y) continue;
            if (inwardSpan(world, half, height, from, to, y)
                    && span(world, half, height, to, to.add(dx, 0, dz), null, -1, -1) == Check.OK) return to;
        }
        return null;
    }

    private static boolean inwardSpan(Access world, double half, double height, Vec3 from, Vec3 to, int y) {
        double minX = Math.min(from.x, to.x) - half, minZ = Math.min(from.z, to.z) - half;
        double maxX = Math.max(from.x, to.x) + half, maxZ = Math.max(from.z, to.z) + half;
        if (!world.border(minX, minZ, maxX, maxZ)) return false;
        boolean overhang = false;
        for (int z = (int) Math.floor(minZ + EPS); z < (int) Math.ceil(maxZ - EPS); z++) {
            for (int x = (int) Math.floor(minX + EPS); x < (int) Math.ceil(maxX - EPS); x++) {
                var hit = clip(half, EPS, from, to, x, z, x + 1, z + 1);
                if (hit == null) continue;
                Column col = world.column(x, z);
                if (col.check != Check.OK || col.y > y) return false;
                if (col.y == y) {
                    if (col.clear < height - EPS) return false;
                } else {
                    // A cardinal translation can only shrink these initial overlaps. All new
                    // footprint and the entire endpoint must have support at the original Y.
                    if (hit.start != 0 || clip(half, EPS, to, to, x, z, x + 1, z + 1) != null) return false;
                    overhang |= col.y < y - 1;
                }
            }
        }
        return overhang && world.edgeBody(half, from.y, from.y + height, from, to) == Check.OK;
    }

    private static boolean valid(Vec3 v) {
        return Double.isFinite(v.x) && Math.abs(v.x) <= 30_000_000 && Double.isFinite(v.z) && Math.abs(v.z) <= 30_000_000
                && Double.isFinite(v.y) && Math.abs(v.y) < 4096;
    }

    private static Check body(Access world, double half, double base, double top, Vec3 a, Vec3 b, LocalSweep.Audit audit) {
        Check check = world.body(half, base, top, a, b);
        return check == Check.OK ? check : refuse(audit, check, "SURFACE_BODY", null);
    }

    static Check refuse(LocalSweep.Audit audit, Check check, String detail, BlockPos p) {
        if (audit != null) audit.fail(check.name(), detail, null, null, p);
        return check;
    }

    static LocalSweep.Plan remaining(Access world, double half, double height, Vec3 position, int index, int n,
                                     LocalSweep.Steps steps, boolean moving, LocalSweep.Audit audit) {
        if (index < 0 || index >= n) return LocalSweep.Plan.refuse(refuse(audit, Check.PATH_CHANGED, "INVALID_CURSOR", null));
        if (n > LocalSweep.MAX_NODES) return LocalSweep.Plan.refuse(refuse(audit, Check.BUDGET, "NODE_LIMIT", null));
        Vec3 from = position, current = steps.at(index);
        for (int i = index; i < n; i++) {
            Vec3 to = i == index ? current : steps.at(i);
            Check result = span(world, half, height, from, to, audit, i == index ? -1 : i - 1, i);
            if (result != Check.OK) return LocalSweep.Plan.refuse(result);
            from = to;
        }
        if (!moving || index == n - 1) return new LocalSweep.Plan(Check.OK, index);
        double tolerance = 2 * half > .75 ? half : .75 - half;
        boolean reached = Math.abs(position.y - current.y) <= EPS && Math.abs(position.x - current.x) <= tolerance
                && Math.abs(position.z - current.z) <= tolerance;
        if (!reached) {
            if (audit != null) audit.transition("SURFACE_APPROACH_NODE", index, null, null);
            return new LocalSweep.Plan(Check.OK, index);
        }
        Vec3 next = steps.at(index + 1);
        var probe = audit == null ? null : new LocalSweep.Audit(false);
        Check shortcut = span(world, half, height, position, next, probe, -1, index + 1);
        int target = shortcut == Check.OK ? index + 1 : index;
        if (audit != null) audit.transition(shortcut == Check.OK ? "SURFACE_ADVANCE_NEXT" : "SURFACE_FOLLOW_CURRENT", target, shortcut, probe);
        return new LocalSweep.Plan(Check.OK, target);
    }
}
