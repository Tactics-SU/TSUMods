package su.tactics.tsubiters.waves;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.Biter;

/** One MOVE owner: certified march motion, a budgeted raid path, or ordinary navigation. */
public final class MarchNavigation extends GroundPathNavigation {
    private static final int RAID_RADIUS = 12;
    private static final int RAID_PADDING = 4;
    private static final double RAID_SPEED = 1.18;
    private final Biter biter;
    private BlockPos raidOrigin;
    private boolean raidBlock;
    private Step permit;
    private FlowStep flowPermit, lastFlow;
    private double marchSpeed;
    enum Drive { MOVE_CURRENT, ADVANCE_NEXT, FLOW, CONTROLLER_HOLD, ENTITY_GATE, NO_PERMIT, PERMIT_MISMATCH }
    private Drive lastDrive;
    private long lastDriveTick = Long.MIN_VALUE;

    Drive driveAt(long tick) { return lastDriveTick == tick ? lastDrive : null; }
    FlowStep flowAt(long tick) { return driveAt(tick) == Drive.FLOW ? lastFlow : null; }

    public MarchNavigation(Biter biter, Level level) {
        super(biter, level);
        this.biter = biter;
    }

    boolean install(Path path, double speed) {
        marchSpeed = speed;
        return biter.waveMarching() && super.moveTo(path, speed);
    }

    record Step(Path path, int cursor, int target, Vec3 from, Vec3 to, float width, float height, long tick) {
        Drive consume(Path active, long now, Vec3 actual, Vec3 liveTarget, float liveWidth, float liveHeight) {
            if (path != active || now != tick || active.isDone() || active.getNextNodeIndex() != cursor
                    || (target != cursor && target != cursor + 1) || target >= active.getNodeCount()
                    || !from.equals(actual) || !to.equals(liveTarget) || width != liveWidth || height != liveHeight) return Drive.PERMIT_MISMATCH;
            if (target == cursor) return Drive.MOVE_CURRENT;
            active.advance();
            return Drive.ADVANCE_NEXT;
        }
    }

    Step step(Path path, int index, long tick) {
        return new Step(path, path.getNextNodeIndex(), index, biter.position(), path.getEntityPosAtNode(biter, index),
                biter.getBbWidth(), biter.getBbHeight(), tick);
    }

    record FlowStep(Vec3 from, Vec3 to, float width, float height, double speed, long tick) {
        boolean matches(Path active, long now, Vec3 actual, float liveWidth, float liveHeight) {
            return active == null && tick == now && from.equals(actual) && width == liveWidth && height == liveHeight;
        }
    }

    void authorize(Step step) { permit = step; flowPermit = null; }
    void authorize(FlowStep flow) { flowPermit = flow; permit = null; }

    boolean raidPath(BlockPos lastVisible) { return raidPath(lastVisible, false, false); }

    boolean raidBlockPath(BlockPos goal) { return raidPath(goal, true, false); }
    boolean raidMachinePath(BlockPos goal) { return raidPath(goal, true, true); }

    private boolean raidPath(BlockPos goal, boolean block, boolean machine) {
        if (biter.waveMarching() || !biter.waveRaid() || !raidTargetMatches(block)
                || biter.waveRaidBiting() || biter.isNoAi() || biter.isPassenger() || goal == null
                || level.isOutsideBuildHeight(goal) || !canUpdatePath()) return false;
        var origin = biter.blockPosition();
        if (!raidRegionReady(origin)) return false;
        stop(); // No cached path or unbudgeted fallback on failure.
        // Bypass GroundPathNavigation's target column reads. The fixed destination is a heuristic
        // even outside the checked region: the finder can return a short partial path towards it.
        // A machine is not a walkable destination. One multi-target search to its free faces,
        // never a jump onto the very block protected by the feet of the attacker.
        var targets = machine ? RaidAssault.approachNodes(goal,biter.getBbWidth()) : Set.of(goal);
        Path found = super.createPath(targets, RAID_PADDING, false, machine ? 0 : 1, RAID_RADIUS);
        if (found != null && machine) {
            for (int i = 1; i < found.getNodeCount(); i++) {
                if (found.getNodePos(i).getY() > goal.getY()) {
                    found.truncateNodes(i);
                    break;
                }
            }
        }
        if (found == null || found.getNodeCount() < 2 || !super.moveTo(found, RAID_SPEED)) {
            stop();
            return false;
        }
        raidOrigin = origin;
        raidBlock = block;
        return true;
    }

    private boolean raidTargetMatches(boolean block) {
        return (biter.waveRaidTarget() == null) == block;
    }

    private boolean raidRegionReady(BlockPos origin) {
        if (!(level instanceof ServerLevel serverLevel)) return false;
        var chunks = serverLevel.getChunkSource();
        int span = RAID_RADIUS + RAID_PADDING;
        int minX = SectionPos.blockToSectionCoord(origin.getX() - span);
        int maxX = SectionPos.blockToSectionCoord(origin.getX() + span);
        int minZ = SectionPos.blockToSectionCoord(origin.getZ() - span);
        int maxZ = SectionPos.blockToSectionCoord(origin.getZ() + span);
        for (int x = minX; x <= maxX; ++x) {
            for (int z = minZ; z <= maxZ; ++z) {
                var chunk = chunks.getChunkNow(x, z);
                if (chunk == null || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)) return false;
            }
        }
        return true;
    }

    @Override public void stop() {
        permit = null;
        flowPermit = null;
        raidOrigin = null;
        raidBlock = false;
        super.stop();
        if (biter.waveRaid()) {
            hasDelayedRecomputation = false;
            holdMove(biter.position());
        }
    }

    @Override public boolean moveTo(Path path, double speed) {
        return !biter.waveMarching() && !biter.waveRaid() && super.moveTo(path, speed);
    }

    @Override public Path createPath(BlockPos target, int accuracy) {
        // This overload would read the target column before delegating to the protected entry.
        return biter.waveRaid() ? null : super.createPath(target, accuracy);
    }

    @Override protected Path createPath(Set<BlockPos> targets, int padding, boolean startAbove, int accuracy, float range) {
        return biter.waveRaid() ? null : super.createPath(targets, padding, startAbove, accuracy, range);
    }

    @Override protected void trimPath() {
        // Flat air/full support was already certified. No native cauldron/sun adjustment or
        // Level reads of raw node coordinates after certification, and no change outside a march.
        if (!biter.waveMarching()) super.trimPath();
    }

    @Override public void tick() {
        if (!biter.waveMarching()) {
            if (biter.waveRaid()) tickRaid();
            else super.tick();
            return;
        }
        // Do not call either of native tick's advance branches during a march. In particular,
        // canCutCorner(false) alone does not disable reached-with-tolerance or airborne advance.
        var step = permit;
        var flow = flowPermit;
        permit = null;
        flowPermit = lastFlow = null;
        var active = getPath();
        var server = biter.getServer();
        var pos = biter.position();
        long now = server == null ? Long.MIN_VALUE : server.getTickCount();
        lastDriveTick = now;
        lastDrive = biter.wavePaused() ? Drive.CONTROLLER_HOLD
                : server == null || !biter.onGround() || biter.isInLiquid() || biter.isPassenger() ? Drive.ENTITY_GATE
                : flow != null ? (flow.matches(active, now, pos, biter.getBbWidth(), biter.getBbHeight()) ? Drive.FLOW : Drive.PERMIT_MISMATCH)
                : step == null ? Drive.NO_PERMIT
                : active == null || active != step.path() || step.target() >= active.getNodeCount() ? Drive.PERMIT_MISMATCH
                : step.consume(active, now, pos, active.getEntityPosAtNode(biter, step.target()), biter.getBbWidth(), biter.getBbHeight());
        if (lastDrive == Drive.MOVE_CURRENT || lastDrive == Drive.ADVANCE_NEXT || lastDrive == Drive.FLOW) {
            if (lastDrive == Drive.FLOW) lastFlow = flow;
            var to = lastFlow == null ? step.to() : lastFlow.to();
            // Y of the already checked full-block support, without getGroundY's Level reads.
            biter.getMoveControl().setWantedPosition(to.x, to.y, to.z, lastFlow == null ? marchSpeed : lastFlow.speed());
        } else {
            holdMove(pos);
        }
    }

    private void tickRaid() {
        if (raidOrigin == null) return;
        if (isDone() || !raidTargetMatches(raidBlock) || biter.waveRaidBiting() || biter.isPassenger()
                || Math.abs(biter.blockPosition().getX() - raidOrigin.getX()) > RAID_RADIUS
                || Math.abs(biter.blockPosition().getZ() - raidOrigin.getZ()) > RAID_RADIUS
                || !raidRegionReady(raidOrigin)) {
            stop();
            return;
        }
        super.tick(); // Only consume the installed path, with the same rectangle still ready.
        if (isDone()) stop();
    }

    private void holdMove(Vec3 pos) {
        // Neutralize pending MOVE input, not knockback, collision, gravity, or the AI as a whole.
        biter.getMoveControl().setWantedPosition(pos.x, pos.y, pos.z, 0);
        biter.setSpeed(0);
        biter.setZza(0);
        biter.setXxa(0);
    }

    @Override protected void doStuckDetection(Vec3 pos) {
        // Vanilla counts wall time since its previous path step; a ticket/column hold must not consume
        // that timeout. The march controller instead checks useful motion on real POSTs and has a hard deadline.
        if (!biter.waveMarching()) super.doStuckDetection(pos);
    }

    @Override public boolean shouldRecomputePath(BlockPos change) {
        return !biter.waveMarching() && !biter.waveRaid() && super.shouldRecomputePath(change);
    }

    @Override public void recomputePath() {
        if (biter.waveRaid()) hasDelayedRecomputation = false;
        else if (!biter.waveMarching()) super.recomputePath();
    }
}
