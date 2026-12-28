package su.tactics.tsubiters.waves;

import net.minecraft.world.phys.Vec3;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;

/** A short-lived witness of real progress, including the ticks between stepping off and landing. */
final class SurfaceHandoff {
    static final int LANDING_TICKS = 9;
    private long driven, last;
    private int revision, cursor;
    private Vec3 end;

    private static double horizontal2(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    void post(long tick, int revision, int cursor, Vec3 from, Vec3 to, Vec3 aim, boolean moving) {
        if (from == null || from.distanceToSqr(to) > 4 || last != tick - 1 || this.revision != revision
                || this.cursor != cursor || !from.equals(end)) end = null;
        if (moving && from != null && aim != null && from.distanceToSqr(to) <= 4
                && horizontal2(from, aim) > horizontal2(to, aim) + 1e-5) {
            this.revision = revision;
            this.cursor = cursor;
            driven = tick;
            end = to;
        }
        if (end != null) end = to;
        last = tick;
    }

    boolean near(long tick, int revision, WaveFlow.Frame f, Vec3 pose, WaveFlow.Sweep sweep) {
        if (f == null || !f.turn() || !pose.equals(end) || last != tick - 1 || tick - driven > 9
                || this.revision != revision || cursor != f.cursor()) return false;
        Vec3 gate = f.at(f.gate(), 0);
        // Unlike a flat corner shortcut, require physical arrival on the actual ledge.
        if (Math.abs(pose.y - gate.y) > LocalSweep.CONTACT_EPS || f.along(pose) < f.gate() - .68
                || horizontal2(pose, gate) > 1.35 * 1.35) return false;
        return sweep.path(pose, gate).check() == Check.OK;
    }

    /** A one-cell hollow need not produce a grounded POST on its floor. Credit only
     * the lower gate, not the next one, when already supported on the exit step. */
    boolean onExit(long tick, int revision, WaveFlow.Frame f, Vec3 pose, Vec3 exit,
                   double half, WaveFlow.Sweep sweep) {
        if (f == null || !f.turn() || !pose.equals(end) || last != tick-1 || driven != last
                || this.revision != revision || cursor != f.cursor() || !(half > 0 && half <= .5)) return false;
        Vec3 gate = f.at(f.gate(), 0);
        double overlap = .5 + half - LocalSweep.CONTACT_EPS;
        if (exit.y != gate.y + 1 || horizontal2(exit,gate) != 1 || Math.abs(pose.y-exit.y) > LocalSweep.CONTACT_EPS
                || Math.abs(pose.x-exit.x) >= overlap || Math.abs(pose.z-exit.z) >= overlap
                || horizontal2(pose,gate) > 1.35*1.35 || f.along(pose) < f.gate()-.68) return false;
        return sweep.path(pose,gate,exit).check() == Check.OK && sweep.path(pose,exit).check() == Check.OK;
    }

    static boolean lowerLanding(Vec3 pose, Check support, WaveFlow.Sweep sweep) {
        if (support != Check.HEIGHT) return false;
        // A stale onGround flag can outlast the support. Test the lower footprint only to classify
        // that wait; never pass a lowered/synthetic origin to the MOVE or pathfinder.
        var below = new Vec3(pose.x, Math.ceil(pose.y - LocalSweep.CONTACT_EPS) - 1, pose.z);
        return sweep.path(below, below).check() == Check.OK;
    }

    static boolean leavingLedge(WaveFlow.Frame f, Vec3 pose, Check support) {
        // Vanilla can still say onGround=true for the first tick clear of the upper shelf.
        // No move or cursor credit here. Let gravity land the body and require a new POST.
        if (support != Check.HEIGHT) return false;
        double dy = pose.y - f.start().y;
        if (Math.abs(dy - 1) < LocalSweep.CONTACT_EPS)
            return horizontal2(pose, f.at(f.gate(), 0)) <= 2.25;
        // A neighbour can also push the body off the *side* of the shelf, before the
        // intended descent. Don't spend a path attempt from the stale grounded pose.
        return f.turn() && Math.abs(dy) < LocalSweep.CONTACT_EPS
                && horizontal2(pose, f.at(f.gate(), 0)) <= 4;
    }
}
