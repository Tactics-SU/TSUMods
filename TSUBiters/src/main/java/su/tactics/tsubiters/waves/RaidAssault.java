package su.tactics.tsubiters.waves;

import java.util.LinkedHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.waves.RaidMind.Mark;

/** Per-series limits for physical block work. No extra pathfinder and no progress from wall time. */
final class RaidAssault {
    static final int CAPACITY = 8, WINDUP = 5, PERIOD = 20;
    private static final int DETOUR = 5;
    private static final double REACH = .85;
    private final Mark rally;
    private int remaining;
    private boolean armed;
    private int worker;
    private long opened = Long.MIN_VALUE;

    RaidAssault(UUID series, BlockPos center) {
        rally = new Mark(series, center.getX() + .5, center.getY(), center.getZ() + .5, 1, false);
    }

    void arm(int count) {
        if (armed || count < 0 || count > 8) throw new IllegalStateException("raid site count");
        armed = count > 0;
        remaining = count;
    }

    void retire() {
        if (remaining <= 0) throw new IllegalStateException("unexpected machine completion");
        --remaining;
    }

    Mark rally() { return armed && remaining == 0 ? rally : null; }
    int remaining() { return remaining; }

    // 1.21.1 Path.getEntityPosAtNode offsets a one-block-wide SMALL by (+1,+1).
    // These eight ground contacts leave a .5 gap from the machine. None overlaps its footprint.
    static Set<BlockPos> approachNodes(BlockPos p,float width) {
        // BIG and BEHEMOTH: vanilla adds 1.5 to node X/Z. Leave two blocks to the centre.
        if (width>=2) return Set.of(p.offset(-3,0,-1),p.offset(-3,0,0),p.offset(1,0,-1),p.offset(1,0,0),
                p.offset(-1,0,-3),p.offset(0,0,-3),p.offset(-1,0,1),p.offset(0,0,1));
        return approachNodes(p);
    }

    static Set<BlockPos> approachNodes(BlockPos p) {
        return Set.of(p.offset(-2, 0, -1), p.offset(-2, 0, 0), p.offset(1, 0, -1), p.offset(1, 0, 0),
                p.offset(-1, 0, -2), p.offset(0, 0, -2), p.offset(-1, 0, 1), p.offset(0, 0, 1));
    }

    static boolean bypass(boolean reached, int nodes, double direct) {
        // Legacy arena: retain the original registered-brick threshold.
        return reached && nodes > 0 && nodes - 1 <= Math.ceil(direct) + DETOUR;
    }

    boolean claim(int actor, long tick) {
        if (tick < opened + PERIOD || (worker != 0 && worker != actor)) return false;
        worker = actor;
        return true;
    }

    void release(int actor, boolean cleared, long tick) {
        if (worker == actor) {
            worker = 0;
            if (cleared) opened = tick;
        }
    }

    /** Short-lived intentions only. Actual occupants are checked by the live sweep;
     * neither a claim nor the absence of one affects direct physical attacks. */
    static final class Ring {
        private record Intent(int actor, AABB body, long until) {}
        private final Intent[] places = new Intent[CAPACITY];

        Vec3 choose(int actor, long tick, Vec3 from, AABB body, BlockPos site, Predicate<Vec3> clear) {
            var center = Vec3.atBottomCenterOf(site);
            if (from.distanceToSqr(center) > 36 || from.y < center.y || from.y > center.y+1 || reaches(body,site)) return null;
            double radius = .80 + Math.max(body.getXsize(),body.getZsize())/2;
            int tried = 0;
            for (int attempt=0; attempt<3; attempt++) {
                int best = -1;
                double score = Double.POSITIVE_INFINITY;
                Vec3 goal = null;
                AABB end = null;
                for (int i=0; i<CAPACITY; i++) {
                    if ((tried & (1<<i)) != 0) continue;
                    int k = i<4 ? i : i+1;
                    var p = center.add((k%3-1)*radius,0,(k/3-1)*radius);
                    var box = body.move(p.subtract(from));
                    if (!reaches(box,site) || occupied(actor,tick,box)) continue;
                    double cost = from.distanceToSqr(p);
                    var prior = places[i];
                    if (prior!=null && prior.actor==actor && prior.until>=tick) cost = -1;
                    if (cost<score) { best=i; score=cost; goal=p; end=box; }
                }
                if (best<0) break;
                tried |= 1<<best;
                if (!clear.test(goal)) continue;
                for (int i=0;i<CAPACITY;i++) if (places[i]!=null && places[i].actor==actor) places[i]=null;
                places[best]=new Intent(actor,end,tick+2);
                return goal;
            }
            return null;
        }

        private boolean occupied(int actor,long tick,AABB box) {
            for (var p:places) if (p!=null && p.actor!=actor && p.until>=tick && p.body.intersects(box)) return true;
            return false;
        }
    }

    /** A short level approach, not a seat and never permission to bite. */
    static Vec3 contactAim(Vec3 pos, AABB body, BlockPos machine) {
        double dx = machine.getX()+.5-pos.x, dz = machine.getZ()+.5-pos.z;
        if (pos.y != machine.getY() || dx*dx + dz*dz > 16 || reaches(body,machine)) return null;
        double range = Math.max(Math.abs(dx), Math.abs(dz));
        double stop = .65 + Math.max(body.getXsize(),body.getZsize())/2;
        if (range <= stop) return null;
        var delta = new Vec3(dx,0,dz).scale(1-stop/range);
        return reaches(body.move(delta),machine) ? pos.add(delta) : null;
    }

    static boolean reaches(AABB box, BlockPos p) {
        if (box.intersects(new AABB(p))) return false;
        double x = gap(box.minX, box.maxX, p.getX()), y = gap(box.minY, box.maxY, p.getY());
        double z = gap(box.minZ, box.maxZ, p.getZ());
        return x * x + y * y + z * z <= REACH * REACH;
    }

    private static double gap(double min, double max, int cell) { return Math.max(0, Math.max(min - cell - 1, cell - max)); }

    record EdgeSpan(Vec3 delta, AABB body, AABB lip) {}

    static EdgeSpan edgeSpan(AABB box, Direction d) {
        Vec3 delta = new Vec3(d.getStepX() * 1.35, 0, d.getStepZ() * 1.35);
        var body = box.deflate(1.e-5);
        var end = body.move(delta);
        return new EdgeSpan(delta, body.expandTowards(delta),
                new AABB(end.minX, end.minY - .15, end.minZ, end.maxX, end.minY, end.maxZ));
    }

    static boolean protectsSupport(boolean sameSeries, double feetY, int blockY) {
        return !sameSeries || feetY < blockY + 1 - 1.e-5;
    }

    /** In-contact workers, not navigational assignments. An idle assignment does not reserve a bite. */
    static final class Contacts {
        private int count;
        boolean full() { return count >= CAPACITY; }
        boolean claim() {
            if (full()) return false;
            ++count;
            return true;
        }
        void release() { --count; }
    }

    /** Bounded dynamic crews. A reservation is made only after physical contact; even then,
     * the caller must recheck it before counting it in the current ETA or committing a strike. */
    static final class Crews<K, V> {
        static final int PER_BLOCK = 4;
        private record Worker<K, V>(K cell, V contact) {}
        private final LinkedHashMap<Integer, Worker<K, V>> workers = new LinkedHashMap<>();

        boolean claim(int actor, K cell, V contact) {
            if (workers.containsKey(actor) || workers.size() >= CAPACITY || live(cell, ignored -> true) >= PER_BLOCK) return false;
            workers.put(actor, new Worker<>(cell, contact));
            return true;
        }

        boolean owns(int actor, K cell) {
            var worker = workers.get(actor);
            return worker != null && worker.cell == cell;
        }

        int live(K cell, Predicate<V> current) {
            int count = 0;
            for (var worker : workers.values()) if (worker.cell == cell && current.test(worker.contact)) ++count;
            return count;
        }

        void release(int actor) { workers.remove(actor); }
    }

    /** A committed removal changes the route for all workers heading to the same objective. */
    static final class PassageRevision {
        private long revision, retryUntil = Long.MIN_VALUE;
        long current() { return revision; }
        boolean retryPath(long tick) { return tick < retryUntil; }
        void opened(long tick) {
            ++revision;
            retryUntil = tick + PERIOD;
        }
    }

    static final class Stalled {
        private Vec3 anchor;
        private long since, retry;

        void reset() { anchor = null; }

        boolean probe(Vec3 feet, long now) {
            if (anchor == null || feet.distanceToSqr(anchor) > .20 * .20) {
                anchor = feet;
                since = now;
                return false;
            }
            if (now < since + 16 || now < retry) return false;
            retry = now + 12;
            return true;
        }
    }

    /** Each swing needs five adjacent active ticks, an unchanged target and contact at both ends. */
    static final class Swing {
        private UUID id;
        private long began, next = Long.MIN_VALUE;
        boolean active() { return id != null; }
        boolean due(long tick) { return active() ? tick >= began + WINDUP : tick >= next; }
        void cancel() { id = null; }
        boolean start(UUID target, long tick) {
            if (target == null || active() || tick < next) return false;
            id = target;
            began = tick;
            next = tick + PERIOD;
            return true;
        }
        boolean finish(UUID target, long tick) {
            boolean hit = id != null && id.equals(target) && tick == began + WINDUP;
            cancel();
            return hit;
        }
    }
}
