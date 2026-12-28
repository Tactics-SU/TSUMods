package su.tactics.tsubiters.waves;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Per-member evidence, not membership and not a movement owner. No world or telemetry reads. */
final class WaveRecovery {
    static final int TAIL_GRACE = 40, LOCAL_TRIES = 3, LOCAL_TICKS = 120, FORWARD_SAMPLES = 3;
    static final long NEVER = Long.MIN_VALUE;
    private static final double STEP = .025;
    record Attempt(int target, BlockPos source, boolean uphillJoin) {
        Attempt(int target, BlockPos source) { this(target, source, false); }
    }
    final Set<Attempt> tried = new HashSet<>();
    long started = NEVER, cause, blockCause, authorized = NEVER, sampled = NEVER, forwardTick = NEVER, usefulTick = NEVER;
    int revision, sector, stalled, poweredStalled, forwardRun, usefulRun;
    int exhaustedThrough = -1; // publication limit, only when we ran out of points, not tries
    boolean exhausted, reportsBlock, waiting;
    Object assignment;
    int node = -1;
    long nodeSince = NEVER;
    double closest;

    boolean active() { return started != NEVER; }

    /** Only the surface controller uses this when there is no checked input left. */
    String surfaceBudgetStop(long tick) {
        if (!active()) return null;
        if (tried.size() >= LOCAL_TRIES) return "LOCAL_ATTEMPT_LIMIT";
        return tick - started >= LOCAL_TICKS ? "LOCAL_TIME_LIMIT" : null;
    }

    void begin(long tick, int rev, int section) {
        if (active()) return;
        started = tick; revision = rev; sector = section;
    }
    void clear() {
        started = NEVER; cause = blockCause = 0; tried.clear(); exhausted = reportsBlock = waiting = false;
        exhaustedThrough = -1;
        resetMotion();
    }
    private void resetMotion() {
        sampled = forwardTick = usefulTick = NEVER; stalled = poweredStalled = forwardRun = usefulRun = 0;
        assignment = null; node = -1; nodeSince = NEVER;
    }

    /** An adjacent pair with a checked native input is an opportunity, even if effective speed is zero.
     * Useful motion must beat the best approach to this assigned node, not merely change XYZ. */
    boolean observe(long tick, boolean adjacent, MarchNavigation.Drive drive, boolean powered, Object order,
                    int next, Vec3 wanted, Vec3 before, Vec3 now, double forwardDelta) {
        if (!adjacent || order == null || wanted == null || (drive != MarchNavigation.Drive.MOVE_CURRENT
                && drive != MarchNavigation.Drive.ADVANCE_NEXT)) { resetMotion(); return false; }
        if (sampled != tick - 1) resetMotion();
        sampled = tick;
        if (assignment != order || node != next) {
            assignment = order; node = next; nodeSince = tick;
            closest = before.distanceTo(wanted);
        }
        double distance = now.distanceTo(wanted);
        boolean useful = powered && distance <= closest - STEP;
        if (useful) { closest = distance; usefulTick = tick; }
        stalled = useful ? 0 : stalled + 1;
        poweredStalled = useful || !powered ? 0 : poweredStalled + 1;
        usefulRun = useful ? usefulRun + 1 : 0;
        if (useful && forwardDelta >= STEP) {
            forwardRun = forwardTick == tick - 1 ? forwardRun + 1 : 1;
            forwardTick = tick;
        } else forwardRun = 0;
        return useful;
    }

    boolean advancing(long postTick) { return forwardTick == postTick && forwardRun >= FORWARD_SAMPLES; }
    boolean stationary(long postTick) { return sampled == postTick && stalled >= WaveRules.STUCK_TICKS; }
    boolean stationaryWithPower(long postTick) { return sampled == postTick && poweredStalled >= WaveRules.STUCK_TICKS; }
}
