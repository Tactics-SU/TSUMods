package su.tactics.tsubiters.waves;

import java.util.function.BiPredicate;
import java.util.function.IntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;

/** A short, live-checked link to the forward surface, not a cursor jump or a shared path. */
final class SurfaceJoin {
    private static final double EPS = LocalSweep.CONTACT_EPS;
    private final int cursor, target;
    private final Vec3 goal;
    private final Heading heading;
    private final boolean uphill, overshoot;
    private BlockPos corner;
    private long lastUseful = Long.MIN_VALUE;
    private double best;

    private SurfaceJoin(int cursor, int target, Vec3 goal, Vec3 from, Heading heading, boolean uphill, boolean overshoot) {
        this.cursor = cursor;
        this.target = target;
        this.goal = goal;
        this.heading = heading;
        this.uphill = uphill;
        this.overshoot = overshoot;
        this.best = goal.distanceTo(from);
    }

    private record Heading(int x, int z) {
        static Heading of(BlockPos from, BlockPos to) {
            int x = Integer.compare(to.getX(), from.getX()), z = Integer.compare(to.getZ(), from.getZ());
            return (x == 0) == (z == 0) ? null : new Heading(x, z);
        }
        boolean follows(BlockPos from, BlockPos to) {
            return Integer.compare(to.getX(), from.getX()) == x && Integer.compare(to.getZ(), from.getZ()) == z;
        }
        double forward(Vec3 from, Vec3 to) { return x * (to.x - from.x) + z * (to.z - from.z); }
    }

    private static Heading heading(int cursor, IntFunction<BlockPos> point) {
        int previous = Math.max(0, cursor - 1);
        return Heading.of(point.apply(previous), point.apply(previous + 1));
    }

    private static boolean straight(Heading heading, int cursor, int target, IntFunction<BlockPos> point) {
        if (heading == null) return false;
        var previous = point.apply(cursor);
        for (int i = cursor + 1; i <= target; i++) {
            var next = point.apply(i);
            if (!heading.follows(previous, next)) return false;
            previous = next;
        }
        return true;
    }

    private static SurfaceJoin straightTarget(Vec3 from, int cursor, int published, IntFunction<BlockPos> point) {
        if (cursor >= published) return null;
        var heading = heading(cursor, point);
        var previous = point.apply(cursor);
        if (heading == null || heading.forward(from, Vec3.atBottomCenterOf(previous)) >= -EPS) return null;
        int limit = Math.min(cursor + WaveRecovery.LOCAL_TRIES + 1, published);
        for (int i = cursor + 1; i <= limit; i++) {
            var next = point.apply(i);
            if (!heading.follows(previous, next)) return null;
            previous = next;
            var to = Vec3.atBottomCenterOf(next);
            double ahead = heading.forward(from, to);
            if (ahead < -EPS) continue;
            // Stop at the first gate not strictly passed; don't extrapolate another span or step up.
            if (ahead <= EPS || Math.abs(to.y - from.y) > EPS || !inRange(from, to, false)
                    || to.distanceToSqr(from) < 1) return null;
            return new SurfaceJoin(cursor, i, to, from, heading, false, true);
        }
        return null;
    }

    /** Presence of a live straight link rules out native goals on the already-passed part of that line. */
    static SurfaceJoin forwardStraight(Vec3 from, int cursor, int published, IntFunction<BlockPos> point, WaveFlow.Sweep sweep) {
        var join = straightTarget(from, cursor, published, point);
        return join != null && sweep.path(from, join.goal).check() == Check.OK ? join : null;
    }

    boolean passed(int i) { return overshoot && i >= cursor && i < target; }

    static SurfaceJoin choose(Vec3 from, int cursor, int published, IntFunction<BlockPos> point, boolean canStep,
                              BiPredicate<Integer, Boolean> untried, WaveFlow.Sweep sweep) {
        var forward = straightTarget(from, cursor, published, point);
        if (forward != null && untried.test(forward.target, false) && sweep.path(from, forward.goal).check() == Check.OK)
            return forward;
        // Keep the N11 range and rise checks. Only the same-height straight overshoot gets one extra index.
        if (cursor >= published) return null;
        var heading = heading(cursor, point);
        for (int pass = 0; pass <= (canStep ? 1 : 0); pass++) {
            boolean uphill = pass == 1;
            for (int i = Math.min(cursor + WaveRecovery.LOCAL_TRIES, published); i > cursor; --i) {
                if ((!uphill && forward != null && i == forward.target) || !straight(heading, cursor, i, point)) continue;
                var to = Vec3.atBottomCenterOf(point.apply(i));
                if (Math.abs(to.y - from.y - pass) > EPS || !inRange(from, to, uphill)
                        || (!uphill && to.distanceToSqr(from) < 1) || !untried.test(i, uphill)) continue;
                if (heading.forward(from, to) <= 0) continue;
                if (sweep.path(from, to).check() == Check.OK) return new SurfaceJoin(cursor, i, to, from, heading, uphill, false);
            }
        }
        // A shove can put a follower around the corner before the previous
        // gate is credited. Move to the next published point, never by projection.
        var turn = point.apply(cursor);
        var next = point.apply(cursor+1);
        var goal = Vec3.atBottomCenterOf(next);
        double distance = goal.distanceToSqr(from);
        if (heading != null && !heading.follows(turn,next) && Math.abs(goal.y-from.y) <= EPS
                && distance > .01 && distance <= 4 && untried.test(cursor+1,false)
                && sweep.path(from,goal).check() == Check.OK) {
            var join = new SurfaceJoin(cursor,cursor+1,goal,from,heading,false,false);
            join.corner = turn.immutable();
            return join;
        }
        return null;
    }

    private static boolean inRange(Vec3 from, Vec3 to, boolean uphill) {
        if (!uphill) return from.distanceToSqr(to) <= 100;
        double dx = to.x - from.x, dz = to.z - from.z;
        return dx * dx + dz * dz <= 4; // same bounded XZ reach as an ordinary swept unit step
    }

    Check check(Vec3 from, boolean canStep, WaveFlow.Sweep sweep) {
        double dy = goal.y - from.y;
        if (corner != null && from.distanceToSqr(goal) > 4) return Check.PATH_CHANGED;
        if ((Math.abs(dy) > EPS && !(uphill && canStep && Math.abs(dy - 1) <= EPS)) || !inRange(from, goal, uphill))
            return Check.HEIGHT;
        return sweep.path(from, goal).check();
    }

    int target() { return target; }
    Vec3 goal() { return goal; }
    boolean uphill() { return uphill; }
    boolean valid(int current, int published, IntFunction<BlockPos> point) {
        return current == cursor && target <= published && Vec3.atBottomCenterOf(point.apply(target)).equals(goal)
                && heading.equals(heading(cursor, point)) && (corner != null ? corner.equals(point.apply(cursor))
                        : straight(heading, cursor, target, point));
    }
    void observe(long tick, Vec3 from, Vec3 pose, boolean drove) {
        lastUseful = Long.MIN_VALUE;
        if (!drove || from == null || from.distanceToSqr(pose) > 4) return;
        double d = goal.distanceTo(pose);
        if (d < best - .01 && d < goal.distanceTo(from) - .01) { best = d; lastUseful = tick; }
    }
    boolean reached(long tick, Vec3 pose) {
        return lastUseful == tick - 1 && pose.distanceToSqr(goal) <= .90 * .90
                && Math.abs(pose.y - goal.y) < LocalSweep.CONTACT_EPS;
    }
}
