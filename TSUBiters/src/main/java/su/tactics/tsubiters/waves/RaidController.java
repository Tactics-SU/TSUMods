package su.tactics.tsubiters.waves;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import su.tactics.tsubiters.Biter;
import su.tactics.tsubiters.waves.RaidMind.Mark;
import su.tactics.tsubiters.waves.WaveRun.Actor;
import su.tactics.tsubiters.waves.WaveRun.Outcome;

/** Server thread only. One series owns the server ledger, including after the last march POST.
 * Nothing here requests tickets, revives unloaded entities or extends the arrival despawn lease. */
final class RaidController implements RaidMind.World {
    private static final int RANGE = 24, PATH_RETRY = 20;
    private final WaveRun run;
    private final RaidMind mind;
    private RaidWork work;
    private boolean queried;
    private final TargetingConditions combat = TargetingConditions.forCombat().range(RANGE).ignoreLineOfSight();
    private final Member[] members = new Member[WaveRules.MAX_TOTAL + 1];
    private final WaveRun.Group[] groups = new WaveRun.Group[WaveRules.MAX_WAVES + 1];
    private int used, live;
    private long scans, probes, requests, installed;
    private long quietTicks;

    String status() {
        int gathered = 0;
        if (work != null) for (int i = 1; i <= used; ++i)
            if (members[i] != null && members[i].job.gathered) ++gathered;
        return "; raid=" + live + " scans=" + scans + " probes=" + probes + " paths=" + installed + "/" + requests
                + (work == null ? "" : work.status() + " gathered=" + gathered
                        + " quietTicks=" + quietTicks + " raidTick=" + now);
    }
    private boolean deciding, closed;
    private long now;

    static final class Member {
        final Actor actor;
        final int index;
        long post, retry;
        boolean retired;
        BlockPos requested;
        RaidWork.Job job;
        Member(Actor actor, int index) {
            this.actor = actor;
            this.index = index;
            post = actor.postTick;
        }
    }

    RaidController(WaveRun run) {
        this.run = run;
        mind = new RaidMind(run.id.getLeastSignificantBits());
    }

    void join(Actor a, long tick) {
        if (closed || a.raider != null || used == WaveRules.MAX_TOTAL || a.deployment.joinTick != tick)
            throw new IllegalStateException("invalid raid handoff");
        if (!queried) {
            queried = true;
            var proposal = new RaidWork(run);
            if (proposal.active()) work = proposal;
        }
        groups[a.group.number] = a.group;
        var m = new Member(a, ++used);
        if (work != null) m.job = new RaidWork.Job(used, tick);
        members[used] = a.raider = m;
        mind.add(used, a.group.number);
        ++live;
        quietTicks = 0;
        a.mob.waveRaid(true);
    }

    net.minecraft.world.phys.Vec3 flank(Actor a, long tick, java.util.function.Predicate<net.minecraft.world.phys.Vec3> clear) {
        return work == null || a.raider == null ? null : work.flank(a.raider.job,a.mob,tick,clear);
    }

    net.minecraft.world.phys.Vec3 contactAim(Actor a, long tick) {
        return work == null || a.raider == null ? null : work.contactAim(a.raider.job,a.mob,tick);
    }

    boolean breaching(Actor a) {
        return work != null && a.raider != null && a.raider.job.obstacle != null;
    }

    private Member find(Biter mob) {
        var a = run.actors.get(mob.getUUID());
        return a != null && a.mob == mob ? a.raider : null;
    }

    void damage(Biter mob, UUID attacker) {
        var m = find(mob);
        if (m != null && !m.retired) mind.damage(m.index, attacker);
    }

    void post(Biter mob, long tick) {
        var m = find(mob);
        if (m != null) m.post = tick;
    }

    void leave(Biter mob) {
        var m = find(mob);
        if (m != null) leave(m.actor);
    }

    void leave(Actor a) {
        var m = a.raider;
        if (m == null) return;
        // A NeoForge target hook can remove an entity synchronously during accept().
        m.retired = true;
        if (!deciding) detach(m);
    }

    private void detach(Member m) {
        if (work != null) work.cancel(m.job, now);
        m.actor.raider = members[m.index] = null;
        --live;
        quietTicks = 0;
        mind.remove(m.index);
        m.actor.mob.waveRaid(false);
    }

    void close() {
        closed = true;
        for (int i = 1; i <= used; ++i) if (members[i] != null) leave(members[i].actor);
    }

    void tick(long tick) {
        if (live == 0 || closed) return;
        if (run.level.getDifficulty() == Difficulty.PEACEFUL) { close(); return; }
        if (tick != now + 1) quietTicks = 0;
        now = tick;
        long before = requests;
        int settled = 0;
        if (work != null) work.refresh(mind);
        for (int i = 1; i <= used; ++i) {
            var m = members[i];
            if (m == null) continue;
            var a = m.actor;
            if (!owned(a)) { detach(m); continue; }
            var order = mind.target(i);
            if (work != null && order != null && !order.threat() && !valid(i, order)) {
                mind.invalidate(i);
                drop(i);
            } else if (order != null && order.threat()) {
                var target = a.mob.waveRaidTarget();
                if (target == null || !target.getUUID().equals(order.id())) {
                    mind.invalidate(i);
                    drop(i);
                }
            }
        }
        deciding = true;
        try {
            mind.tick(tick, this);
            // Threats get the chance to interrupt a swing before any block commit.
            if (work != null) for (int i = 1; i <= used; ++i) {
                var m = members[i];
                if (m == null || m.retired) continue;
                var order = mind.target(i);
                if (order != null && order.threat()) continue;
                if (order != null && !valid(i, order)) { mind.invalidate(i); drop(i); }
                var a = m.actor;
                var b = a.mob;
                boolean active = ready(i) && (!b.waveMarching() || a.readyForMove);
                var focus = a.deployment.focus == null ? run.target : a.deployment.focus;
                work.tick(m.job, b, tick, active, b.wavePaused(), focus,
                        () -> !closed && !m.retired && owned(a) && ready(m.index)
                                && (!b.waveMarching() || a.readyForMove) && b.getTarget() == null,
                        site -> run.deployMachine(a, site, tick));
                if (active && m.job.gathered && b.getNavigation().isDone()) ++settled;
            }
            // Count consecutive real all-member ticks, not elapsed time between status samples.
            quietTicks = settled != 0 && settled == live && requests == before ? quietTicks + 1 : 0;
        } finally {
            deciding = false;
            for (int i = 1; i <= used; ++i)
                if (members[i] != null && members[i].retired) detach(members[i]);
        }
    }

    private boolean owned(Actor a) {
        return a.mob.waveRaid() && a.mob.isAlive() && !a.mob.isRemoved() && a.mob.level() == run.level
                && run.level.getEntity(a.id) == a.mob && run.ledger.owns(a.mob);
    }

    @Override public boolean ready(int i) {
        var m = members[i];
        return m != null && !m.retired && m.post == now - 1 && run.level.isPositionEntityTicking(m.actor.mob.blockPosition());
    }

    private Biter mob(int i) { return members[i].actor.mob; }
    @Override public double x(int i) { return mob(i).getX(); }
    @Override public double y(int i) { return mob(i).getY(); }
    @Override public double z(int i) { return mob(i).getZ(); }
    @Override public RaidMind.State state(int i) {
        var b = mob(i);
        if (b.waveRaidBiting()) return RaidMind.State.BITING;
        if (work != null && b.waveRaidTarget() == null && !b.waveMarching()) return work.state(members[i].job);
        return b.waveMarching() || !b.getNavigation().isDone() || b.waveRaidTarget() != null
                ? RaidMind.State.MOVING : RaidMind.State.FREE;
    }

    @Override public void scan(int group) {
        ++scans;
        var g = groups[group];
        double x0 = Double.POSITIVE_INFINITY, z0 = x0, x1 = -x0, z1 = -x0;
        for (var a : g.members) {
            if (a.raider == null || !ready(a.raider.index)) continue;
            x0 = Math.min(x0, a.mob.getX()); x1 = Math.max(x1, a.mob.getX());
            z0 = Math.min(z0, a.mob.getZ()); z1 = Math.max(z1, a.mob.getZ());
        }
        if (x1 < x0) return;
        // No entity query in the individual goal. The player list supplies candidates, never sightings.
        for (var p : run.level.players()) {
            if (p.isSpectator() || p.isCreative() || !p.isAlive() || p.isRemoved()
                    || p.getX() < x0 - RANGE || p.getX() > x1 + RANGE
                    || p.getZ() < z0 - RANGE || p.getZ() > z1 + RANGE) continue;
            mind.offer(group, playerMark(p));
        }
        g.signals.refresh(now); // also shared by stepDeploy in this PRE
        if (work != null) work.offer(mind, group);
        else for (var c : g.signals.current()) mind.offer(group, bearing(c));
    }

    static Mark bearing(WaveSignals.Choice c) {
        var pos = c.focus();
        // Identity follows the known block and cause, not the fluctuating emission level.
        return new Mark(new UUID(c.kind().hashCode(), BlockPos.containing(pos).asLong()),
                pos.x, pos.y, pos.z, c.priority(), false);
    }

    private static Mark playerMark(ServerPlayer p) {
        return new Mark(p.getUUID(), p.getX(), p.getY(), p.getZ(), 100, true);
    }

    private ServerPlayer player(UUID id) {
        return run.level.getEntity(id) instanceof ServerPlayer p ? p : null;
    }

    @FunctionalInterface interface Loaded { boolean test(int x, int z); }

    // Include both sides of voxel boundaries and adjacent shapes.
    static boolean rayReady(double x, double z, double tx, double tz, Loaded loaded) {
        if (!(Math.abs(tx - x) <= RANGE && Math.abs(tz - z) <= RANGE)) return false;
        int x0 = (int)Math.floor(Math.min(x, tx) - 1) >> 4;
        int z0 = (int)Math.floor(Math.min(z, tz) - 1) >> 4;
        int x1 = (int)Math.floor(Math.max(x, tx) + 1) >> 4;
        int z1 = (int)Math.floor(Math.max(z, tz) + 1) >> 4;
        for (int cx = x0; cx <= x1; ++cx) for (int cz = z0; cz <= z1; ++cz)
            if (!loaded.test(cx, cz)) return false;
        return true;
    }

    @Override public boolean visible(int i, Mark hint) {
        ++probes;
        var b = mob(i);
        var p = player(hint.id());
        return p != null && b.distanceToSqr(p) <= RANGE * RANGE && combat.test(b, p)
                && rayReady(b.getX(), b.getZ(), p.getX(), p.getZ(),
                    (cx, cz) -> {
                        var chunk = run.level.getChunkSource().getChunkNow(cx, cz);
                        return chunk != null && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL);
                    })
                && b.hasLineOfSight(p); // PRE: Sensing may still cache the preceding entity tick
    }

    @Override public Mark observation(int i, Mark hint) {
        var p = player(hint.id());
        return p == null ? null : playerMark(p);
    }

    @Override public boolean routable(int i, Mark mark) {
        return mark.threat() || (work != null && valid(i, mark));
    }

    @Override public boolean valid(int i, Mark mark) {
        if (mark.threat() || work == null) return true;
        var m = members[i];
        return m != null && !m.retired && m.actor.outcome == Outcome.ARRIVED && !m.actor.mob.waveMarching()
                && work.valid(m.job, m.actor.mob, mark, now);
    }

    @Override public int capacity(Mark mark) {
        return mark.threat() || work == null ? Integer.MAX_VALUE : work.capacity(mark);
    }

    @Override public boolean accept(int i, Mark target) {
        var m = members[i];
        var b = m.actor.mob;
        if (!ready(i) || !owned(m.actor)) return false;
        if (!target.threat()) {
            if (!valid(i, target)) return false;
            if (b.waveRaidTarget() != null) drop(i);
            if (work == null) return true; // Ordinary signals remain passive bearings.
            if (b.getTarget() != null) return false;
            work.select(m.job, b, target, now);
            m.retry = now;
            m.requested = null;
            return true;
        }
        var p = player(target.id());
        var from = b.position();
        if (p == null || !b.acceptRaidTarget(p)) return false;
        if (m.retired || !owned(m.actor) || p != player(target.id()) || !from.equals(b.position())
                || p.getX() != target.x() || p.getY() != target.y() || p.getZ() != target.z()
                || (m.actor.outcome == Outcome.IN_FLIGHT && !run.deployCombat(m.actor, p, now))) {
            drop(i);
            return false;
        }
        if (work != null) work.cancel(m.job, now);
        m.retry = now;
        m.requested = null;
        return true;
    }

    @Override public void drop(int i) {
        if (work != null) work.cancel(members[i].job, now);
        var b = mob(i);
        if (b.getTarget() != null) b.setTarget(null);
        if (!b.waveMarching()) b.getNavigation().stop();
        members[i].requested = null;
    }

    @Override public boolean needsPath(int i, Mark target) {
        var m = members[i];
        var b = m.actor.mob;
        if (m.retired || b.waveMarching() || now < m.retry || b.waveRaidBiting()) return false;
        if (!target.threat()) return work != null && valid(i, target) && work.needsPath(m.job, b);
        var p = b.waveRaidTarget();
        if (p == null || !target.id().equals(p.getUUID())) return false;
        // Navigation must not use a hidden player's current position, even to suppress a request.
        if (b.distanceToSqr(target.x(), target.y(), target.z()) < 1.0) return false;
        return b.getNavigation().isDone() || m.requested == null || !m.requested.equals(BlockPos.containing(target.x(), target.y(), target.z()));
    }

    @Override public void path(int i, Mark target) {
        if (!ready(i) || !needsPath(i, target)) return;
        var m = members[i];
        m.retry = now + PATH_RETRY;
        ++requests;
        if (!target.threat()) {
            if (work.path(m.job, m.actor.mob, now)) ++installed;
            return;
        }
        m.requested = BlockPos.containing(target.x(), target.y(), target.z());
        if (((MarchNavigation)m.actor.mob.getNavigation()).raidPath(m.requested)) ++installed;
    }
}
