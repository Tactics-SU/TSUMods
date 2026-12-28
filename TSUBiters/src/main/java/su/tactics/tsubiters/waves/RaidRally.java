package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Server-thread, shared by all groups of the series. Slots are claims, not entity positions. */
final class RaidRally {
    // SMALL is one block wide. Leave half a block between nominal footprints; do not pack at touching distance.
    static final double STEP = 1.5, LOCAL = 1.5, ENTER = .28, EXIT = .55, FEET = 1.e-3;
    private static final int PATH_LIMIT = 4, REMOTE_PROBES = 8, LOCAL_PROBES = 3;
    private static final long APPROACH_LEASE = 80, STEP_LEASE = 24, RETRY = 6;

    interface Space {
        boolean terrain(Vec3 from, Vec3 to);
        boolean people(Vec3 from, Vec3 to);
    }

    enum Drive { NONE, STOP, LOCAL }
    private enum Stage { STEP, QUEUED, PATH, APPROACH, HELD }
    private record Approach(Slot slot, Vec3 turn) {}

    private static final class Slot {
        final int index;
        final Vec3 at;
        Place owner;
        Slot(int index, Vec3 at) { this.index = index; this.at = at; }
    }

    static final class Place {
        private Slot slot;
        private Stage stage;
        private BitSet refused, failedPaths;
        private Vec3 anchor, parked, turn, entry, exit;
        private long until, next, seenVacancy;
        private int paths, probes;

        Vec3 position() { return slot == null ? null : slot.at; }
        Vec3 steer() { return turn == null ? position() : turn; }
        boolean gathered() { return stage == Stage.HELD; }
        boolean queued() { return stage == Stage.QUEUED; }
        boolean following() { return stage == Stage.PATH; }
    }

    private final ArrayList<Slot> slots = new ArrayList<>();
    private final Vec3 center;
    private long vacancies;

    RaidRally(BlockPos center, int total) {
        // A disk with spare edge positions, unlike a filled square. This grows the formation,
        // never the per-actor locality threshold. With 24: 37 slots; with 200: 249 slots.
        this.center = Vec3.atBottomCenterOf(center);
        double radius = Math.sqrt((total + Math.max(8, total * .2)) / Math.PI) + .25;
        int n = (int)radius;
        for (int z = -n; z <= n; ++z) for (int x = -n; x <= n; ++x) {
            if (x * x + z * z <= radius * radius)
                slots.add(new Slot(slots.size(), new Vec3(center.getX() + .5 + x * STEP, center.getY(), center.getZ() + .5 + z * STEP)));
        }
    }

    private void claim(Place p, Slot slot, Stage stage, long until) {
        release(p);
        if (slot.owner != null) throw new IllegalStateException("occupied rally slot");
        slot.owner = p;
        p.slot = slot;
        p.stage = stage;
        p.until = until;
    }

    private void release(Place p) {
        if (p.slot != null) {
            p.slot.owner = null;
            if (p.gathered()) ++vacancies; // Wake blocked neighbours only for a real occupant leaving.
            p.slot = null;
        }
        p.parked = p.turn = p.entry = p.exit = null;
        p.stage = null;
    }

    void cancel(Place p) {
        release(p);
        p.refused = p.failedPaths = null;
        p.anchor = null;
        p.paths = p.probes = 0;
        p.next = 0;
    }

    /** Lost tick readiness never leaves a gathered flag or claim behind. Keep the path budget. */
    boolean suspend(Place p, long now) {
        if (p.slot == null) return false;
        release(p);
        p.anchor = null;
        p.next = now + RETRY;
        return true;
    }

    private void fail(Place p, long now) {
        if (p.stage == Stage.STEP) {
            if (p.refused == null) p.refused = new BitSet();
            p.refused.set(p.slot.index);
        } else {
            if (p.failedPaths == null) p.failedPaths = new BitSet();
            p.failedPaths.set(p.slot.index);
        }
        release(p);
        p.next = now + RETRY;
    }

    BlockPos request(Place p) {
        if (!p.queued() || p.paths >= PATH_LIMIT) return null;
        ++p.paths;
        return BlockPos.containing(p.slot.at);
    }

    // Issued only by the existing two-per-tick approach queue. Avoid a natively rounded
    // endpoint when a free site has a clear level link. Other members move and push normally;
    // only the terrain is a permanent obstacle. Check the actual footprint again at arrival.
    boolean approach(Place p, Vec3 from, long now, Space world) {
        if (!p.queued() || p.paths == 0) return false;
        Vec3 to = p.slot.at;
        double length = from.distanceTo(to);
        if (length > 12 || Math.abs(from.y - to.y) > FEET || !world.people(to, to)) return false;
        if (!link(from, to, world) && !detour(p, from, to, world)) return false;
        p.stage = Stage.APPROACH;
        p.until = now + (p.entry == null ? APPROACH_LEASE : 2 * APPROACH_LEASE);
        return true;
    }

    // Try a bounded dogleg through an existing gap or around an edge before falling back
    // to the one native request. No block identity, world coordinate or wall length assumed.
    private static boolean detour(Place p, Vec3 from, Vec3 to, Space world) {
        boolean alongZ = Math.abs(to.z - from.z) >= Math.abs(to.x - from.x);
        double start = alongZ ? from.x : from.z, end = alongZ ? to.x : to.z;
        // Aim between two open columns, not tangent to a corner. The body may still be
        // up to ENTER from the aiming point when MoveControl turns onto the next leg.
        double middle = Math.rint((start + end) / 2);
        for (int i = 0; i < 9; ++i) {
            double lane = middle + ((i + 1) / 2) * ((i & 1) == 1 ? 1 : -1);
            Vec3 entry = alongZ ? new Vec3(lane, from.y, from.z) : new Vec3(from.x, from.y, lane);
            Vec3 exit = alongZ ? new Vec3(lane, to.y, to.z) : new Vec3(to.x, to.y, lane);
            if (!link(entry, exit, world) || !link(from, entry, world) || !link(exit, to, world)) continue;
            Vec3 margin = alongZ ? new Vec3(ENTER, 0, 0) : new Vec3(0, 0, ENTER);
            if (!link(entry.add(margin), exit.add(margin), world)
                    || !link(entry.subtract(margin), exit.subtract(margin), world)) continue;
            p.entry = entry;
            p.exit = exit;
            return true;
        }
        return false;
    }

    private static boolean link(Vec3 from, Vec3 to, Space world) {
        int legs = Math.max(1, (int)Math.ceil(from.distanceTo(to) / 3));
        Vec3 a = from;
        for (int i = 1; i <= legs; ++i) {
            Vec3 b = from.lerp(to, (double)i / legs);
            if (!world.terrain(a, b)) return false;
            a = b;
        }
        return true;
    }

    void pathResult(Place p, boolean installed, long now) {
        if (!installed) fail(p, now);
        else {
            p.stage = Stage.PATH;
            p.until = now + APPROACH_LEASE;
        }
    }

    void blockedPath(Place p, long now) { fail(p, now); }

    Drive tick(Place p, Vec3 from, long now, boolean navDone, Space world) {
        if (p.gathered()) {
            var to = p.slot.at;
            if (from.distanceToSqr(to) <= EXIT * EXIT && world.terrain(from, to)) {
                p.parked = from;
                return Drive.NONE;
            }
            release(p); // Displacement: seek a nearby free position, never evict a neighbour.
            p.anchor = null;
            p.next = now;
        }
        if (p.stage == Stage.APPROACH) {
            Vec3 to = p.slot.at;
            double distance = from.distanceTo(to);
            if (now >= p.until || Math.abs(from.y - to.y) > FEET) {
                fail(p, now);
                return Drive.STOP;
            }
            if (distance <= ENTER && world.terrain(from, to) && world.people(from, from)) {
                p.stage = Stage.HELD;
                p.parked = from;
                p.turn = null;
                return Drive.STOP;
            }
            if (p.entry != null && from.distanceToSqr(p.entry) <= ENTER * ENTER) p.entry = null;
            if (p.entry == null && p.exit != null && from.distanceToSqr(p.exit) <= ENTER * ENTER) p.exit = null;
            Vec3 aim = p.entry != null ? p.entry : p.exit != null ? p.exit : to;
            double span = from.distanceTo(aim);
            p.turn = span <= LOCAL ? aim : from.lerp(aim, LOCAL / span);
            if (world.terrain(from, p.turn)) return Drive.LOCAL;
            fail(p, now);
            return Drive.STOP;
        }
        if (p.stage == Stage.STEP) {
            Vec3 to = p.slot.at;
            if (from.distanceToSqr(to) <= ENTER * ENTER && world.terrain(from, to) && world.people(from, from)) {
                p.stage = Stage.HELD;
                p.parked = from;
                return Drive.STOP;
            }
            if (now < p.until) {
                if (local(from, to) && clear(world, from, to)) {
                    p.turn = null;
                    return Drive.LOCAL;
                }
                if (p.turn != null && from.distanceToSqr(p.turn) > ENTER * ENTER
                        && local(from, p.turn) && clear(world, from, p.turn)) return Drive.LOCAL;
            }
            fail(p, now);
            return Drive.STOP;
        }
        boolean expired = p.following() && !navDone && now >= p.until;
        Drive idle = expired ? Drive.STOP : Drive.NONE;
        if ((p.following() && navDone) || (p.slot != null && now >= p.until)) {
            // Try local acquisition as soon as the path ends, not another path to the same point.
            fail(p, now);
            p.next = now;
            p.probes = 0;
        }
        if (now < p.next) return idle;
        p.next = now + RETRY;
        if (p.anchor == null || p.anchor.distanceToSqr(from) >= .5 * .5 || p.seenVacancy != vacancies) {
            p.anchor = from;
            p.seenVacancy = vacancies;
            p.probes = 0;
            // A moved approach or a vacated position changes the local problem. It cannot refill path budget.
            p.refused = null;
        }
        if (p.probes >= LOCAL_PROBES) return idle;
        ++p.probes;
        Approach local = nearest(p, from, world, true);
        if (local != null) {
            claim(p, local.slot, Stage.STEP, now + STEP_LEASE);
            p.turn = local.turn;
            if (local.turn == null && from.distanceToSqr(local.slot.at) <= ENTER * ENTER && world.people(from, from)) {
                p.stage = Stage.HELD;
                p.parked = from;
                return Drive.STOP;
            }
            return Drive.LOCAL;
        }
        if (p.slot == null && p.paths < PATH_LIMIT && navDone) {
            Approach approach = nearest(p, from, world, false);
            if (approach != null) claim(p, approach.slot, Stage.QUEUED, now + APPROACH_LEASE);
        }
        return idle;
    }

    private Approach nearest(Place p, Vec3 from, Space world, boolean local) {
        // Bounded disk. Sort only the ≤9 local positions, or at most the eight closest remote
        // candidates from the entire disk. An unsuccessful tick never searches a graph.
        var best = new ArrayList<Slot>(local ? 9 : REMOTE_PROBES);
        // Prefer the inside for approaching members. Filling the nearest outer ring first
        // blocks every later path while the middle remains completely empty.
        var order = Comparator.comparingDouble((Slot s) -> from.distanceToSqr(s.at)
                + (local ? 0 : 2 * center.distanceToSqr(s.at)));
        for (Slot s : slots) {
            if ((s.owner != null && s.owner != p) || (p.refused != null && p.refused.get(s.index))
                    || (!local && p.failedPaths != null && p.failedPaths.get(s.index))) continue;
            if (local != local(from, s.at)) continue;
            int limit = local ? 9 : REMOTE_PROBES;
            if (best.size() == limit && order.compare(s, best.getLast()) >= 0) continue;
            int i = best.size();
            while (i > 0 && order.compare(s, best.get(i - 1)) < 0) --i;
            best.add(i, s);
            if (best.size() > limit) best.removeLast();
        }
        for (Slot s : best) if (clear(world, local ? from : s.at, s.at)) return new Approach(s, null);
        if (local) for (Slot s : best) {
            // Straight slots first. If a body clips the diagonal, try the two axis-aligned
            // sweeps to the same nearby slot; this isn't a search over nodes or terrain.
            if (Math.abs(from.x - s.at.x) <= ENTER || Math.abs(from.z - s.at.z) <= ENTER) continue;
            Vec3 turn = new Vec3(s.at.x, s.at.y, from.z);
            if (clear(world, from, turn) && clear(world, turn, s.at)) return new Approach(s, turn);
            turn = new Vec3(from.x, s.at.y, s.at.z);
            if (clear(world, from, turn) && clear(world, turn, s.at)) return new Approach(s, turn);
        }
        return null;
    }

    private static boolean clear(Space world, Vec3 from, Vec3 to) {
        return world.terrain(from, to) && world.people(from, to);
    }

    private static boolean local(Vec3 from, Vec3 to) {
        return Math.abs(from.y - to.y) <= FEET && from.distanceToSqr(to) <= LOCAL * LOCAL;
    }

    /** Never drive deeper into a crowd. Existing overlap may unwind only away from its center. */
    static boolean blocks(Vec3 from, Vec3 to, double half, double height, AABB other, boolean separating) {
        double low = Math.min(from.y, to.y), high = Math.max(from.y, to.y) + height;
        if (!SurfaceSweep.intersects(half, low, high, from, to, other)) return false;
        if (!separating || !SurfaceSweep.intersects(half, low, high, from, from, other)
                || SurfaceSweep.intersects(half, low, high, to, to, other)) return true;
        double cx = (other.minX + other.maxX) * .5, cz = (other.minZ + other.maxZ) * .5;
        return (from.x - cx) * (to.x - cx) < 0 || (from.z - cz) * (to.z - cz) < 0;
    }

    /** Already parked footprints are not useful waypoints for a native approach. */
    boolean crossesParked(Place p, Vec3 from, Vec3 to, double half, double height) {
        for (Slot s : slots) {
            if (s.owner == null || s.owner == p || !s.owner.gathered()) continue;
            if (Math.abs(s.at.x - from.x) > Math.abs(to.x - from.x) + 2
                    || Math.abs(s.at.z - from.z) > Math.abs(to.z - from.z) + 2) continue;
            Vec3 at = s.owner.parked;
            var body = new AABB(at.x - half, at.y, at.z - half, at.x + half, at.y + height, at.z + half);
            if (blocks(from, to, half, height, body, true)) return true;
        }
        return false;
    }
}
