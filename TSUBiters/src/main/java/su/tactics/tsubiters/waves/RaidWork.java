package su.tactics.tsubiters.waves;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.Biter;
import su.tactics.tsubiters.waves.RaidMind.Mark;
import su.tactics.tsubiters.waves.RaidSites.Site;

/** Only an explicitly commissioned site can turn a bearing into physical work. */
final class RaidWork {
    private final RaidSites sites;
    private final RaidAssault assault;
    private final RaidAssault.Crews<Site, Worker> crews = new RaidAssault.Crews<>();
    private record Worker(Job job, Biter biter) {}
    private static final double MAX_BREACH_APPROACH = 2.5;
    private final LinkedHashMap<UUID, Machine> machines = new LinkedHashMap<>();
    private final RaidRally rally;
    private final ServerLevel level;
    private final int ground;
    private final BlockPos entry;
    private long depthSlice = Long.MIN_VALUE;
    private final WaveRules.Box rallyBounds;
    private long machineHits, wallHits, bypasses, openings, denials, destroyed, lost, directApproaches;

    private static final class Machine {
        final Site site;
        final Mark mark;
        final RaidAssault.Contacts contacts = new RaidAssault.Contacts();
        final RaidAssault.Ring ring = new RaidAssault.Ring();
        final RaidAssault.PassageRevision passage = new RaidAssault.PassageRevision();
        boolean available, done, entered;
        RaidDepth search;
        int front, audit, nearby, lastNearby;
        long retrySearch, refreshAt, observedAt = Long.MIN_VALUE;
        java.util.List<RaidBurrow.Section> sections;
        final java.util.Set<BlockPos> widening = new java.util.HashSet<>();
        Machine(Site site) {
            this.site = site;
            var p = site.pos();
            mark = new Mark(site.id(), p.getX() + .5, p.getY(), p.getZ() + .5, site.priority(), false);
        }
    }

    static final class Job {
        final int index;
        final RaidAssault.Swing swing = new RaidAssault.Swing();
        final RaidAssault.Stalled stalled = new RaidAssault.Stalled();
        Machine goal, direct;
        Site obstacle, denied;
        Vec3 localFrom;
        RaidSites.Lane lane;
        RaidSites.Witness approachBlock;
        long approachUntil, passageRevision;
        RaidRally.Place place;
        UUID excluded;
        long retryAt, probe, lease, contactProbe, deniedUntil;
        boolean working, gathered;
        int misses;
        Job(int index, long now) {
            this.index = index;
            contactProbe = now + index % 5;
        }
    }

    RaidWork(WaveRun run) {
        sites = new RaidSites(run.level, run.id, run.target, b -> {
            var actor = run.actors.get(b.getUUID());
            return actor != null && actor.mob == b && run.ledger.owns(b);
        });
        sites.open();
        assault = new RaidAssault(run.id, run.targetBlock);
        level = run.level;
        var center = run.targetBlock;
        ground = center.getY();
        entry = center.immutable();
        rally = new RaidRally(center, run.schedule.count * run.size);
        rallyBounds = new WaveRules.Box(center.getX() - 18, center.getZ() - 18, 37, 37);
        // First DEPLOY assignments precede the controller's first refresh on this tick.
        for (var site : sites.machines()) {
            var machine = new Machine(site);
            machine.available = sites.available(site);
            machines.put(site.id(), machine);
        }
        if (!machines.isEmpty()) assault.arm(machines.size());
    }

    boolean active() { return !machines.isEmpty(); }
    String status() {
        return "; machines=" + assault.remaining() + "/" + machines.size() + " bites=" + machineHits
                + " destroyed=" + destroyed + " lostSites=" + lost + " wallHits=" + wallHits
                + " openings=" + openings + " bypasses=" + bypasses + " refusals=" + denials
                + " directApproaches=" + directApproaches;
    }

    void refresh(RaidMind mind) {
        for (var m : machines.values()) {
            if (m.done) continue;
            // Missing chunk: wait. Confirmed identity change: abandon without claiming a kill.
            m.available = sites.available(m.site);
            if (m.site.retired()) {
                m.done = true;
                if (m.site.destroyed()) ++destroyed; else ++lost;
                assault.retire();
                mind.forget(m.mark.id());
            }
        }
    }

    void offer(RaidMind mind, int group) {
        for (var m : machines.values()) if (m.available) mind.offer(group, m.mark);
        if (assault.rally() != null) mind.offer(group, assault.rally());
    }

    int capacity(Mark mark) { return machines.containsKey(mark.id()) ? RaidAssault.CAPACITY : Integer.MAX_VALUE; }

    // A ground attack still uses the real swept body. The shared N19 shaft only certifies 2x2.
    static boolean fitsShaft(double width,double height) { return width<=2 && height<=2; }

    boolean valid(Job j, Biter b, Mark mark, long now) {
        if (mark == assault.rally()) return true;
        var goal = machines.get(mark.id());
        return goal != null && goal.available && !goal.site.retired()
                && (goal.site.pos().getY()>=ground-1 || b.getY()<=goal.site.pos().getY()+.60
                        || fitsShaft(b.getBbWidth(),b.getBbHeight()))
                && (now >= j.retryAt || !mark.id().equals(j.excluded));
    }

    void select(Job j, Biter b, Mark mark, long now) {
        cancel(j, now);
        b.getNavigation().stop();
        if (mark == assault.rally()) j.place = new RaidRally.Place();
        else j.goal = machines.get(mark.id());
        j.probe = now + j.index % 5;
    }

    void cancel(Job j, long now) {
        release(j, false, now);
        j.goal = null;
        if (j.place != null) rally.cancel(j.place);
        j.place = null;
        j.gathered = false;
        j.misses = 0;
        j.stalled.reset();
    }

    private void release(Job j, boolean opened, long now) {
        assault.release(j.index, opened, now);
        crews.release(j.index);
        j.lane = null;
        j.approachBlock = null;
        if (j.direct != null) j.direct.contacts.release();
        j.direct = null;
        j.working = false;
        j.obstacle = null;
        j.localFrom = null;
        j.swing.cancel();
    }

    RaidMind.State state(Job j) {
        if (j.working) return j.obstacle != null ? RaidMind.State.BREACHING : RaidMind.State.BITING;
        return j.goal != null || (j.place != null && !j.gathered) ? RaidMind.State.MOVING : RaidMind.State.FREE;
    }

    boolean needsPath(Job j, Biter b) {
        if (j.working || j.obstacle != null || j.approachBlock != null || j.gathered || !b.getNavigation().isDone()) return false;
        if (depth(j, b) && j.goal.search != null && j.goal.search.route() != null) return false;
        return j.goal != null || (j.place != null && j.place.queued() && rallyReady(b));
    }

    boolean path(Job j, Biter b, long now) {
        var nav = (MarchNavigation)b.getNavigation();
        if (j.place != null) {
            var destination = rally.request(j.place);
            if (destination == null) return false;
            if (rally.approach(j.place, b.position(), now, new RallySpace(b))) {
                ++directApproaches;
                return true;
            }
            // Do not reject an entire route around a wall because its far end is occupied.
            // Revalidate the next step from the moving body and hand off locally when near.
            boolean installed = nav.raidBlockPath(destination);
            rally.pathResult(j.place, installed, now);
            return installed;
        }
        if (depth(j, b)) {
            var m = j.goal;
            if (now < m.retrySearch || depthSlice == now || !b.onGround()) return false;
            depthSlice = now;
            if (m.search == null) m.search = new RaidDepth(entry, m.site.pos());
            m.search.advance(sites::depthCost, 64);
            if (m.search.done()) {
                m.retrySearch = now + 60;
                if (m.search.route() == null) m.search = null;
                else {
                    m.front = m.audit = 1;
                    m.refreshAt = now + 100;
                    m.sections = RaidBurrow.sections(m.search.route());
                    m.nearby = m.lastNearby = 0;
                }
            }
            return false;
        }
        var destination = j.goal.site.pos();
        boolean installed = nav.raidMachinePath(destination);
        // Evaluate the path already charged to this actor, not a second speculative search.
        Path path = installed ? nav.getPath() : null;
        var lane = sites.lane(j.goal.site);
        if (lane != null) {
            // Give the normal path queue a chance to use an opening, not another speculative search.
            if (j.goal.passage.retryPath(now)) {
                j.misses = 0;
                return installed;
            }
            j.passageRevision = j.goal.passage.current();
            var passage = sites.passage(b, lane);
            if (passage != null && passage.front() != null) {
                long work = breachTicks(b, passage, now);
                if (work > 0) {
                    double around = detourLength(b, path, passage);
                    if (RaidBreachCost.bypass(Double.isFinite(around), around, passage.delta().length(), raidPace(b), work)) ++bypasses;
                    else if (startBreach(j, b, passage, now) || startApproach(j, b, passage, now)) return false;
                }
            }
        }
        Site block = lane == null ? sites.blocking(b, j.goal.site) : null;
        if (block != null) {
            double direct = Math.sqrt(destination.distSqr(b.blockPosition()));
            if (path != null && path.getEndNode() != null && path.getEndNode().asBlockPos().equals(path.getTarget())
                    && RaidAssault.bypass(path.canReach(), path.getNodeCount(), direct)) ++bypasses;
            else if (sites.contact(b, block) && assault.claim(j.index, now)) {
                nav.stop();
                j.obstacle = block;
                j.lease = now + 100;
                j.probe = now;
                j.misses = 0;
                return false;
            }
        }
        if (installed) j.misses = 0;
        else if (++j.misses >= 3) backoff(j, now);
        return installed;
    }

    private boolean depth(Job j, Biter b) {
        if (j.goal == null || sites.lane(j.goal.site) == null) return false;
        var p = j.goal.site.pos();
        return p.getY() < ground - 1 && ground - p.getY() <= 12 && b.getY() > p.getY() + .60
                && Math.abs(entry.getX()-p.getX()) <= 12 && Math.abs(entry.getZ()-p.getZ()) <= 12;
    }

    private boolean dig(Job j, Biter b, long now, java.util.List<BlockPos> cells, boolean optional) {
        var m = j.goal;
        for (var c : cells) {
            if (!RaidPassage.reaches(b.getBoundingBox(), new AABB(c))) continue;
            int cost = sites.depthCost(c);
            if (cost <= 0 || optional && (cost > 3 || !m.widening.contains(c) && m.widening.size() >= 12)) continue;
            var passage = sites.localPassage(b, new RaidSites.Lane(m.site, null, c));
            if (passage == null || passage.front() == null || !c.equals(passage.front().pos())) continue;
            j.passageRevision = m.passage.current();
            if (startBreach(j,b,passage,now)) {
                if (optional) m.widening.add(c);
                return true;
            }
        }
        return false;
    }

    /** Keep one common front. Trailing members follow already cleared steps; nobody
     * digs a parallel shaft just because their personal line to the source is blocked. */
    private void descend(Job j, Biter b, long now) {
        var m = j.goal;
        if (m.search == null || m.search.route() == null || !m.available || !b.getNavigation().isDone()) return;
        var steps = m.search.route().steps();
        if (m.observedAt != now) {
            m.lastNearby = m.observedAt == now-1 ? m.nearby : 0;
            m.nearby = 0;
            m.observedAt = now;
            // Recheck even the faces which were air at planning time, once per group.
            if (!m.entered && (now >= m.refreshAt && m.front < steps.size()
                    || !RaidBurrow.clearPrefix(steps, m.front, m.audit, sites::depthCost))) {
                m.search = null;
                m.passage.opened(now);
                return;
            }
            if (++m.audit >= m.front) m.audit = 1;
        }
        while (m.front < steps.size()) {
            var step = steps.get(m.front);
            boolean clear = true;
            for (var c : RaidBurrow.face(steps, m.front)) {
                int cost = sites.depthCost(c);
                if (cost < 0 || cost > 0 && !step.cut().contains(c)) {
                    if (!m.entered) { m.search = null; m.passage.opened(now); }
                    return;
                }
                if (cost != 0) clear = false;
            }
            if (!clear) break;
            ++m.front;
        }
        int end = Math.min(m.front, steps.size()-1);
        var to = RaidBurrow.waypoint(steps, end, b.getX(), b.getY(), b.getZ());
        if (!m.entered && m.front < steps.size()) {
            var step = steps.get(m.front);
            boolean near = step.at().distToCenterSqr(b.position()) <= 9;
            if (near) ++m.nearby;
            if (j.swing.due(now) && now >= j.probe) {
                j.probe = now + 3;
                if (dig(j,b,now,step.cut(),false)) return;
                if (near && m.lastNearby >= 2 && sites.roomForExtras()) {
                    var section = m.sections.get(m.front);
                    if (dig(j,b,now,section.normal(),true)
                            || m.lastNearby >= 4 && dig(j,b,now,section.crowded(),true)) return;
                }
            }
        }
        var delta = new Vec3(to.getX()-b.getX(), 0, to.getZ()-b.getZ());
        if (delta.lengthSqr() < .01) return;
        if (delta.lengthSqr() > 1) delta = delta.normalize();
        if (sites.depthStep(b, delta)) {
            var dest = b.position().add(delta);
            b.getMoveControl().setWantedPosition(dest.x, dest.y, dest.z, .85);
        }
    }

    private static boolean complete(Path path) {
        return path != null && path.canReach() && path.getEndNode() != null && path.getEndNode().asBlockPos().equals(path.getTarget());
    }

    private static double detourLength(Biter b, Path path, RaidSites.Passage passage) {
        if (!complete(path)) return Double.NaN;
        double length = 0;
        Vec3 origin = b.position(), at = origin;
        var body = b.getBoundingBox();
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); ++i) {
            Vec3 next = path.getEntityPosAtNode(b, i);
            var step = new RaidPassage(body.move(at.subtract(origin)), next.subtract(at));
            // A native node predicate need not agree with the exact body, e.g. under a low roof.
            // Don't call it a bypass if its polyline still intersects the obstruction it would avoid.
            for (var block : passage.blocks()) for (var shape : block.shapes())
                if (Double.isFinite(step.entry(shape))) return Double.NaN;
            length += at.distanceTo(next);
            at = next;
        }
        return length;
    }

    private static double raidPace(Biter b) {
        // Estimate on flat terrain from the same speed scale as the installed raid path.
        return b.getAttributeValue(Attributes.MOVEMENT_SPEED) * 1.18;
    }

    private long breachTicks(Biter b, RaidSites.Passage passage, long now) {
        long ticks = 0;
        for (var block : passage.blocks()) {
            int bites = sites.remainingBites(block.pos());
            if (bites <= 0) return 0; // No complete, breakable direct passage in the probe.
            int contacts = 1;
            if (block == passage.front()) {
                var site = sites.discovered(block.pos());
                if (site != null) {
                    int live = crews.live(site, worker -> now < worker.job.lease && sameWork(worker.job, site, worker.biter)
                            && sites.contact(worker.biter, site, worker.job.lane));
                    contacts = Math.max(1, Math.min(RaidAssault.Crews.PER_BLOCK, live + (sites.atFront(b, passage) ? 1 : 0)));
                }
            }
            // No speculative credit on later cells or for actors that have only been routed here.
            ticks += RaidBreachCost.ticks(bites, contacts, RaidAssault.WINDUP, RaidAssault.PERIOD);
        }
        return ticks;
    }

    private boolean startBreach(Job j, Biter b, RaidSites.Passage passage, long now) {
        if (passage == null || passage.front() == null || !passage.front().reaches()) return false;
        var block = sites.adopt(b, passage);
        if (block == null || denied(j, block, now) || !crews.claim(j.index, block, new Worker(j, b))) return false;
        b.getNavigation().stop();
        j.obstacle = block;
        j.lane = passage.lane();
        j.approachBlock = null;
        j.localFrom = j.lane.exit() == null ? null : b.position();
        j.lease = now + 100;
        j.probe = now;
        j.misses = 0;
        return true;
    }

    private boolean startApproach(Job j, Biter b, RaidSites.Passage passage, long now) {
        if (passage.front().reaches() || denied(j, sites.discovered(passage.front().pos()), now)
                || !canApproach(b, passage)) return false;
        var witness = sites.witness(passage.front().pos());
        if (witness == null) return false;
        b.getNavigation().stop();
        j.lane = passage.lane();
        j.approachBlock = witness;
        j.approachUntil = now + RaidAssault.PERIOD;
        return true;
    }

    private boolean canApproach(Biter b, RaidSites.Passage passage) {
        Vec3 from = b.position();
        Vec3 step = passage.clearPrefix();
        double distance = step.length();
        if (distance < .10 || distance > MAX_BREACH_APPROACH) return false;
        var space = new RallySpace(b);
        return space.terrain(from, from.add(step)) && space.people(from, from.add(step));
    }

    private void approach(Job j, Biter b, long now) {
        var p = now < j.approachUntil && sites.unchanged(j.approachBlock) ? sites.localPassage(b, j.lane) : null;
        if (p != null && p.front() != null && p.front().pos().equals(j.approachBlock.pos()) && sites.unchanged(j.approachBlock)) {
            if (startBreach(j, b, p, now)) return;
            if (!p.front().reaches() && canApproach(b, p)) {
                Vec3 to = b.position().add(p.clearPrefix());
                b.getMoveControl().setWantedPosition(to.x, to.y, to.z, .70);
                return;
            }
        }
        b.getNavigation().stop();
        release(j, false, now);
    }

    private void backoff(Job j, long now) {
        j.excluded = j.goal.mark.id();
        j.retryAt = now + 100;
        release(j, false, now);
    }

    private boolean sameWork(Job j, Site target, Biter b) {
        if (!target.obstacle()) return j.direct != null && j.direct.site == target;
        if (j.obstacle != target) return false;
        if (target.discovered()) return crews.owns(j.index, target) && j.lane != null
                && (j.lane.cut() == null || j.goal != null && !j.goal.entered && j.goal.search != null
                    && j.passageRevision == j.goal.passage.current() && target.pos().equals(j.lane.cut()))
                && (j.localFrom != null ? j.localFrom.distanceToSqr(b.position()) <= .20 * .20
                : j.goal != null && j.goal.site == j.lane.goal());
        return j.localFrom != null ? j.localFrom.distanceToSqr(b.position()) <= .20 * .20
                : j.goal != null && sites.blocking(b, j.goal.site) == target;
    }

    private static boolean rallyReady(Biter b) {
        return b.waveRaid() && !b.waveMarching() && b.getTarget() == null && !b.isNoAi()
                && b.onGround() && !b.isPassenger() && !b.isInLiquid();
    }

    private boolean parkedClear(RaidRally.Place place, Biter b, Path path) {
        if (path == null || path.isDone()) return true;
        var from = b.position();
        Vec3 to = path.getEntityPosAtNode(b, path.getNextNodeIndex());
        return from.distanceToSqr(to) <= .05 * .05
                || !rally.crossesParked(place, from, to, b.getBbWidth() / 2.0, b.getBbHeight());
    }

    private void rallyTick(Job j, Biter b, long now, boolean ready) {
        var nav = b.getNavigation();
        var place = j.place;
        if (!ready || !rallyReady(b)) {
            if (rally.suspend(place, now)) nav.stop();
            j.gathered = false;
            return;
        }
        if (place.following() && !parkedClear(place, b, nav.getPath())) {
            nav.stop();
            rally.blockedPath(place, now);
        }
        var drive = rally.tick(place, b.position(), now, nav.isDone(), new RallySpace(b));
        switch (drive) {
            case STOP -> nav.stop();
            case LOCAL -> {
                if (!nav.isDone()) nav.stop();
                Vec3 to = place.steer();
                b.getMoveControl().setWantedPosition(to.x, to.y, to.z, .70);
            }
            default -> { }
        }
        j.gathered = place.gathered();
    }

    private final class RallySpace implements RaidRally.Space {
        private final Biter actor;
        private final double half, height;
        private SurfaceWorld view;

        RallySpace(Biter actor) {
            this.actor = actor;
            half = actor.getBbWidth() / 2.0;
            height = actor.getBbHeight();
        }

        @Override public boolean terrain(Vec3 from, Vec3 to) {
            if (Math.abs(from.y - to.y) > RaidRally.FEET) return false;
            if (view == null) view = new SurfaceWorld(level, rallyBounds, null, true, actor);
            // Fixed feet plane: permit movement and declare arrival only across supported clear terrain.
            var base = new Vec3(from.x, to.y, from.z);
            return SurfaceSweep.span(view, half, height, base, to, null, -1, -1) == FlatTerrain.Check.OK;
        }

        @Override public boolean people(Vec3 from, Vec3 to) {
            var box = new AABB(from.x - half, from.y, from.z - half, from.x + half, from.y + height, from.z + half);
            for (var other : level.getEntities(actor, box.expandTowards(to.subtract(from)),
                    e -> e.isPushable() || e.canBeCollidedWith())) {
                if (RaidRally.blocks(from, to, half, height, other.getBoundingBox(), true)) return false;
            }
            return true;
        }
    }

    private boolean denied(Job j, Site s, long now) { return s != null && s == j.denied && now < j.deniedUntil; }

    Vec3 flank(Job j, Biter b, long now, Predicate<Vec3> clear) {
        if (j.working || j.obstacle != null || j.direct != null || b.getTarget() != null) return null;
        Machine best = null;
        for (var m : machines.values()) {
            if (!m.available || m.contacts.full() || denied(j,m.site,now)
                    || b.position().distanceToSqr(Vec3.atBottomCenterOf(m.site.pos()))>36) continue;
            if (RaidAssault.reaches(b.getBoundingBox(),m.site.pos())) return null;
            if ((best==null || m.site.priority()>best.site.priority()) && sites.available(m.site)) best=m;
        }
        return best==null ? null : best.ring.choose(j.index,now,b.position(),b.getBoundingBox(),best.site.pos(),clear);
    }

    Vec3 contactAim(Job j, Biter b, long now) {
        if (j.working || j.obstacle != null || j.direct != null || b.getTarget() != null) return null;
        Vec3 aim = null;
        int priority = 0;
        for (var m : machines.values()) {
            if (!m.available || m.contacts.full() || m.site.priority() <= priority || denied(j,m.site,now)) continue;
            var candidate = RaidAssault.contactAim(b.position(),b.getBoundingBox(),m.site.pos());
            if (candidate == null || !sites.available(m.site)) continue;
            aim = candidate;
            priority = m.site.priority();
        }
        return aim;
    }

    private Machine direct(Job j, Biter b, long now) {
        Machine best = null;
        for (var m : machines.values()) {
            // Fixed registry (at most eight), with the cheap reach gate before any ray.
            if (!m.available || m.contacts.full() || denied(j, m.site, now)
                    || best != null && best.site.priority() >= m.site.priority()) continue;
            if (sites.contact(b, m.site)) best = m;
        }
        return best;
    }

    void tick(Job j, Biter b, long now, boolean ready, boolean deploymentIdle, Vec3 focus,
              BooleanSupplier owns, Predicate<Site> deployMachine) {
        boolean deploy = b.waveMarching();
        if (!ready || b.getTarget() != null || !b.onGround() || b.isPassenger() || b.isInLiquid() || b.isNoAi()) {
            if (j.approachBlock != null) b.getNavigation().stop();
            release(j, false, now);
            j.stalled.reset();
            if (j.place != null) rallyTick(j, b, now, false);
            return;
        }
        if (j.lane != null && j.lane.exit() == null
                && (j.goal == null || j.passageRevision != j.goal.passage.current())) {
            // A different worker changed the corridor, even if our own cell is unchanged.
            release(j, false, now);
        }
        if (j.direct == null && !j.swing.active() && now >= j.contactProbe && j.swing.due(now)) {
            j.contactProbe = now + 5;
            var m = direct(j, b, now);
            if (m != null) {
                release(j, false, now);
                if (m.contacts.claim()) {
                    if (!deploy || deployMachine.test(m.site)) {
                        if (m.search != null && !m.entered) { m.entered = true; m.passage.opened(now); }
                        j.direct = m;
                        j.probe = now;
                    } else m.contacts.release();
                }
            }
        }
        Site target = j.direct == null ? j.obstacle : j.direct.site;
        if (target != null) {
            if (target.retired() || (target.obstacle() && now >= j.lease)) {
                release(j, target.destroyed(), now);
            } else if (j.swing.due(now) && now >= j.probe) {
                j.probe = now + 5;
                if (!sameWork(j, target, b) || !(target.discovered() ? sites.contact(b, target, j.lane) : sites.contact(b, target)))
                    release(j, false, now);
                else if (!j.swing.active()) {
                    if (j.swing.start(target.id(), now)) {
                        b.getNavigation().stop();
                        j.working = true;
                        b.raidSwing(target.pos());
                    }
                } else if (!j.swing.finish(target.id(), now)) release(j, false, now);
                else if (!sites.strike(b, target, () -> owns.getAsBoolean() && sameWork(j, target, b), j.lane)) {
                    ++denials;
                    j.denied = target;
                    j.deniedUntil = now + 100;
                    if (j.goal != null && (j.goal.site == target || target.obstacle())) backoff(j, now);
                    else release(j, false, now);
                } else {
                    if (target.obstacle()) ++wallHits; else ++machineHits;
                    if (target.destroyed()) {
                        if (target.obstacle()) {
                            ++openings;
                            if (target.discovered() && j.lane != null && j.lane.exit() == null && j.goal != null) {
                                j.goal.passage.opened(now);
                                j.goal.refreshAt = now + 100;
                            }
                        }
                        release(j, target.obstacle(), now);
                    }
                }
            }
            // Attack/lease and a path or edge step never drive the same entity tick.
            j.stalled.reset();
            return;
        }
        if (j.approachBlock != null) {
            approach(j, b, now);
            return;
        }
        if (!deploy && depth(j,b)) {
            descend(j,b,now);
            return;
        }
        if ((!deploy || deploymentIdle) && b.getNavigation().isDone() && !j.gathered) {
            if ((now + j.index) % 4 == 0 && j.stalled.probe(b.position(), now)) {
                boolean elevated = b.getY() > ground + .5 && b.getAttributeValue(Attributes.MOVEMENT_SPEED) > 1e-6;
                boolean mayBreach = assault.remaining() > 0 && (deploy || elevated || j.goal != null && j.misses > 0);
                Vec3 toward = j.goal == null ? focus : Vec3.atCenterOf(j.goal.site.pos());
                var escape = sites.escape(b, toward, elevated, mayBreach);
                if (escape != null && escape.edge() != null) {
                    b.getNavigation().stop();
                    b.push(escape.edge().getStepX() * .50, 0, escape.edge().getStepZ() * .50);
                    return;
                }
                if (escape != null && !denied(j, escape.block(), now) && assault.claim(j.index, now)) {
                    b.getNavigation().stop();
                    j.obstacle = escape.block();
                    j.localFrom = b.position();
                    j.lease = now + 100;
                    j.probe = now + 1;
                    return;
                }
                // No speculative floor/landing search. In RAID at machine height the
                // budgeted route already decides bypass vs breach; don't undercut it here.
                if (mayBreach && (deploy || elevated && (j.goal == null || b.getY() > j.goal.site.pos().getY() + .60))
                        && breachExit(j, b, toward, elevated, now)) return;
            }
        } else j.stalled.reset();
        if (j.place != null) rallyTick(j, b, now, true);
    }

    private boolean breachExit(Job j, Biter b, Vec3 focus, boolean elevated, long now) {
        var goal = j.goal == null ? sites.discoveryGoal() : j.goal.site;
        if (sites.lane(goal) == null) return false;
        // On the ground, face the actual registered objective, never an arbitrary deploy seat.
        Vec3 toward = elevated ? focus : Vec3.atCenterOf(goal.pos());
        double dx = toward.x - b.getX(), dz = toward.z - b.getZ();
        Direction x = dx >= 0 ? Direction.EAST : Direction.WEST;
        Direction z = dz >= 0 ? Direction.SOUTH : Direction.NORTH;
        Direction first = Math.abs(dx) >= Math.abs(dz) ? x : z;
        Direction side = first == x ? z : x;
        RaidSites.Passage best = null;
        long bestTicks = Long.MAX_VALUE;
        for (Direction d : new Direction[]{first, side, side.getOpposite(), first.getOpposite()}) {
            var p = sites.localPassage(b, new RaidSites.Lane(goal, d));
            // A clear or unknown direction is not evidence of entrapment.
            if (p == null || p.front() == null || p.front().pos().equals(goal.pos())) return false;
            if (!p.front().reaches()
                    || denied(j, sites.discovered(p.front().pos()), now)) continue;
            long ticks = breachTicks(b, p, now);
            if (ticks > 0 && ticks < bestTicks) {
                bestTicks = ticks;
                best = p;
            }
        }
        return startBreach(j, b, best, now);
    }
}
