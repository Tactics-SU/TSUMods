package su.tactics.tsubiters.waves;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** A bounded two-search detour back to the SAME published waypoint. Never follows the partial object. */
final class WaveBypassJoin {
    enum Step { NONE, APPROACH, REJOIN }
    static final int TIMEOUT = 180;
    private static final double ANCHOR_RADIUS_SQR = .55 * .55;
    record Hint(BlockPos anchor, int revision, int cursor, long cause) {}

    Hint pending;
    boolean spent, walking, atAnchor;
    long deadline;

    // Both endpoints are native feet (SMALL's width grid uses +1, not a half-block centre).
    static Vec3 feet(BlockPos p, float width) {
        double offset = (int) (width + 1f) / 2.0;
        return new Vec3(p.getX() + offset, p.getY(), p.getZ() + offset);
    }

    static BlockPos hint(Path partial, BlockPos previous, BlockPos goal, Vec3 from, float width, float range) {
        if (partial == null || partial.canReach() || partial.getNodeCount() < 2 || !goal.equals(partial.getTarget())) return null;
        BlockPos at = partial.getNodePos(partial.getNodeCount() - 1);
        if (at.getY() != goal.getY() || at.equals(goal) || previous.getY() != goal.getY()) return null;
        int dx = goal.getX() - previous.getX(), dz = goal.getZ() - previous.getZ();
        if ((dx == 0) == (dz == 0)) return null;
        int sign = Integer.signum(dx != 0 ? dx : dz);
        Vec3 end = feet(at, width), begin = feet(previous, width), finish = feet(goal, width);
        double q = dx != 0 ? end.x : end.z, start = dx != 0 ? begin.x : begin.z, target = dx != 0 ? finish.x : finish.z;
        double here = dx != 0 ? from.x : from.z, across = dx != 0 ? end.z - finish.z : end.x - finish.x;
        return (q - start) * sign >= 1 && (q - here) * sign >= .75 && (target - q) * sign >= 0
                && Math.abs(across) >= 1 && Math.abs(across) <= 5
                && end.distanceToSqr(from) < range * range && end.distanceToSqr(finish) <= 36 ? at : null;
    }

    boolean arm(BlockPos anchor, int revision, int cursor, long cause, long tick) {
        if (spent || pending != null) return false;
        pending = new Hint(anchor.immutable(), revision, cursor, cause);
        deadline = tick + TIMEOUT;
        return true;
    }

    boolean current(int revision, int cursor, long tick) {
        return pending != null && pending.revision() == revision && pending.cursor() == cursor && tick <= deadline;
    }

    Step nextSearch() { return !spent ? Step.APPROACH : atAnchor ? Step.REJOIN : Step.NONE; }
    void issue(Step phase) { if (phase == Step.APPROACH) spent = true; else atAnchor = false; }
    void installed() { walking = true; }
    void anchorReached() { walking = false; atAnchor = true; }
    void finish() { pending = null; walking = atAnchor = false; }

    static boolean reached(Path active, Vec3 post, float width) {
        return active != null && active.getNextNodeIndex() == active.getNodeCount() - 1
                && post.distanceToSqr(feet(active.getTarget(), width)) <= ANCHOR_RADIUS_SQR;
    }
}
