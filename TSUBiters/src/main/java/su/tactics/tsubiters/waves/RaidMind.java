package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;

/** Server-thread raid decisions. A group scan is not an actor's observation. */
final class RaidMind {
    enum State {FREE, MOVING, BREACHING, BITING}

    record Mark(UUID id, double x, double y, double z, int priority, boolean threat) {}

    interface World {
        void scan(int group);
        boolean ready(int actor);
        State state(int actor);
        double x(int actor);
        double y(int actor);
        double z(int actor);
        boolean visible(int actor, Mark player);

        /** Called immediately after visible=true. Override if LOS confirms a newer position than the scan hint. */
        default Mark observation(int actor, Mark hint) { return hint; }

        /** An addressable order can use the same path queue as a personally seen threat. */
        default boolean routable(int actor, Mark mark) { return mark.threat(); }

        /** May reject a remembered candidate as well as a currently held assignment. */
        default boolean valid(int actor, Mark mark) { return true; }

        /** Limit on new signal assignments across all groups, not an eviction policy. */
        default int capacity(Mark mark) { return Integer.MAX_VALUE; }

        boolean accept(int actor, Mark target);
        void drop(int actor);
        boolean needsPath(int actor, Mark target);
        void path(int actor, Mark target);
    }

    private static final int EVALUATIONS = 12;
    private static final int SIGHTS = 8;
    private static final int PATHS = 2;
    private static final int COMPARES = 8;
    private static final int SCAN_INTERVAL = 20;
    private static final int MARK_TTL = 60;
    private static final int SIGHT_TTL = 100;
    private static final int HIT_TTL = 120;
    private static final int MISSED_SIGHT_PAUSE = 60;
    private static final int THREATS = 32;
    private static final int SLOTS = THREATS + 8;
    private static final long THREAT_MASK = (1L << THREATS) - 1;
    private static final long SIGNAL_MASK = ((1L << SLOTS) - 1) & ~THREAT_MASK;
    private static final byte UNTRIED = 0, DECLINED = 1, ACCEPTED = 2;

    private static final class Entry {
        final int slot;
        final long episode;
        Mark mark;
        long expires;
        boolean forgotten;

        Entry(int slot, long episode, Mark mark, long expires) {
            this.slot = slot;
            this.episode = episode;
            this.mark = mark;
            this.expires = expires;
        }
    }

    private static final class Group {
        final int id;
        final Entry[] slots = new Entry[SLOTS];
        final Map<UUID, Entry> byId = new HashMap<>();
        int members;
        long occupied, nextScan = Long.MIN_VALUE, episode;

        Group(int id) { this.id = id; }

        void expire(long tick) {
            for (long remaining = occupied; remaining != 0; remaining &= remaining - 1) {
                Entry entry = slots[Long.numberOfTrailingZeros(remaining)];
                if (tick >= entry.expires) remove(entry);
            }
        }

        void forget(UUID id) {
            Entry entry = byId.get(id);
            if (entry == null) return;
            entry.forgotten = true;
            remove(entry);
        }

        private void remove(Entry entry) {
            byId.remove(entry.mark.id());
            slots[entry.slot] = null;
            occupied &= ~(1L << entry.slot);
        }

        void offer(Mark mark, long tick) {
            Entry existing = byId.get(mark.id());
            if (existing != null) {
                if (existing.mark.threat() == mark.threat()) {
                    existing.mark = mark;
                    existing.expires = tick + MARK_TTL;
                }
                return;
            }
            long free = ~occupied & (mark.threat() ? THREAT_MASK : SIGNAL_MASK);
            if (free == 0) return;
            int slot = Long.numberOfTrailingZeros(free);
            Entry entry = new Entry(slot, ++episode, mark, tick + MARK_TTL);
            slots[slot] = entry;
            occupied |= 1L << slot;
            byId.put(mark.id(), entry);
        }
    }

    private static final class Hit {
        final UUID id;
        long version, expires;
        int bonus;

        Hit(UUID id) { this.id = id; }
    }

    private static final class Actor {
        final int id;
        final Group group;
        final long[] episodes = new long[THREATS];
        final long[] triedHit = new long[THREATS];
        final long[] nextSight = new long[THREATS];
        final byte[] decision = new byte[THREATS];
        Hit[] hits;
        Mark target;
        Entry assignment;
        long seenUntil, due, evaluation;
        int threatCursor, signalCursor;
        boolean alternate;
        Actor pathPrev, pathNext;

        Actor(int id, Group group) {
            this.id = id;
            this.group = group;
        }

        void touch(Entry entry) {
            int slot = entry.slot;
            if (episodes[slot] != entry.episode) {
                episodes[slot] = entry.episode;
                triedHit[slot] = 0;
                nextSight[slot] = Long.MIN_VALUE;
                decision[slot] = UNTRIED;
            }
        }

        Hit hitFor(UUID id, long tick) {
            if (hits != null) for (Hit hit : hits) {
                if (hit != null && hit.expires > tick && hit.id.equals(id)) return hit;
            }
            return null;
        }
    }

    // Active assignments only. A shared player is counted across wave groups.
    private static final class Occupancy {
        int count;
    }

    private final long seed;
    private final Map<Integer, Actor> actors = new HashMap<>();
    private final Map<Integer, Group> groups = new HashMap<>();
    private final ArrayList<Group> scanOrder = new ArrayList<>();
    private final PriorityQueue<Actor> due = new PriorityQueue<>(
            Comparator.comparingLong((Actor actor) -> actor.due).thenComparingInt(actor -> actor.id));
    private final Map<UUID, Occupancy> players = new HashMap<>();
    private final Map<UUID, Occupancy> signals = new HashMap<>();
    private long tick, hitVersion;
    private boolean started;
    private int sights;
    private Group scanning;
    private Actor pathFirst, pathLast;

    RaidMind(long seed) { this.seed = seed; }

    void add(int actor, int group) {
        if (actor <= 0 || group <= 0 || actors.containsKey(actor)) return;
        Group found = groups.get(group);
        if (found == null) {
            found = new Group(group);
            groups.put(group, found);
            scanOrder.add(found);
        }
        found.members++;
        Actor member = new Actor(actor, found);
        actors.put(actor, member);
        if (started) scheduleFirst(member);
    }

    void remove(int actor) {
        Actor member = actors.remove(actor);
        if (member == null) return;
        due.remove(member);
        clear(member);
        if (--member.group.members == 0) {
            groups.remove(member.group.id);
            scanOrder.remove(member.group);
        }
    }

    void damage(int actor, UUID attacker) {
        Actor member = actors.get(actor);
        if (member == null || attacker == null) return;
        if (member.hits == null) member.hits = new Hit[4];
        int oldest = 0;
        for (int i = 0; i < member.hits.length; i++) {
            Hit hit = member.hits[i];
            if (hit != null && hit.id.equals(attacker)) {
                oldest = i;
                break;
            }
            Hit previous = member.hits[oldest];
            if (previous != null && (hit == null || hit.version < previous.version)) oldest = i;
        }
        Hit hit = member.hits[oldest];
        if (hit == null || !hit.id.equals(attacker)) member.hits[oldest] = hit = new Hit(attacker);
        hit.bonus = hit.version != 0 && hit.expires > tick ? 40 : 20;
        hit.version = ++hitVersion;
        hit.expires = started ? tick + HIT_TTL : Long.MAX_VALUE;
    }

    void offer(int group, Mark mark) {
        if (scanning != null && scanning.id == group && valid(mark)) scanning.offer(mark, tick);
    }

    /** Release group memory now. Holders drop their assignment on their next service. */
    void forget(UUID id) {
        for (Group group : scanOrder) group.forget(id);
    }

    Mark target(int actor) {
        Actor member = actors.get(actor);
        return member == null ? null : member.target;
    }

    void invalidate(int actor) {
        Actor member = actors.get(actor);
        if (member != null) clear(member);
    }

    void tick(long tick, World world) {
        if (started && tick <= this.tick) return; // A second callback must not refill this tick's budgets.
        this.tick = tick;
        if (!started) {
            started = true;
            for (Actor member : actors.values()) {
                scheduleFirst(member);
                if (member.hits != null) {
                    for (Hit hit : member.hits) if (hit != null) hit.expires = tick + HIT_TTL;
                }
            }
        }
        for (int i = 0; i < scanOrder.size(); i++) {
            Group group = scanOrder.get(i);
            if (tick < group.nextScan) continue;
            group.nextScan = tick + SCAN_INTERVAL;
            group.expire(tick);
            scanning = group;
            try {
                world.scan(group.id);
            } finally {
                scanning = null;
            }
        }
        sights = SIGHTS;
        for (int i = 0; i < EVALUATIONS && sights > 0; i++) {
            Actor member = due.peek();
            if (member == null || tick < member.due) break;
            due.remove();
            evaluate(member, world);
            // Leave headroom for contention within the desired 20–40 tick window.
            member.due = tick + 20 + spread(member, ++member.evaluation, 18);
            due.add(member);
        }
        servicePaths(world);
    }

    private void scheduleFirst(Actor member) {
        member.due = tick + spread(member, 0, 20);
        due.add(member);
    }

    private int spread(Actor member, long salt, int bound) {
        return (int) Long.remainderUnsigned(mix(seed ^ ((long) member.id << 32) ^ salt), bound);
    }

    private void evaluate(Actor a, World world) {
        dropInvalid(a, world);
        if (!world.ready(a.id)) return;
        State state = world.state(a.id);
        Group group = a.group;
        long threats = group.occupied & THREAT_MASK;
        long signals = group.occupied & SIGNAL_MASK;
        Entry current = a.target != null && a.target.threat() ? group.byId.get(a.target.id()) : null;
        if (current != null && (!current.mark.threat() || tick >= current.expires)) current = null;
        int budget = COMPARES - (current == null ? 0 : 1);
        // Both candidate classes advance independently within the same comparison budget.
        // Local combat can be locked even without a route assignment.
        int signalBudget = !locked(state) && (a.target == null || !a.target.threat())
                ? Math.min(Long.bitCount(signals), threats == 0 ? budget : budget / 2) : 0;
        int left = budget - signalBudget;
        Entry threat = null;
        double threatDistance = 0;
        long chosenHit = 0;
        if (group.occupied == 0) return;
        double x = world.x(a.id), y = world.y(a.id), z = world.z(a.id);
        // Recent direct damage can bring its attacker to the front, but cannot supply an observation.
        if (a.hits != null) {
            for (Hit hit : a.hits) {
                if (left == 0) break;
                if (hit == null || tick >= hit.expires) continue;
                Entry entry = group.byId.get(hit.id);
                if (entry == null || entry == current || !entry.mark.threat()) continue;
                left--;
                if (hit.version > chosenHit && candidate(a, entry, world) && eligible(a, entry, hit.version)) {
                    threat = entry;
                    chosenHit = hit.version;
                    threatDistance = distance(entry.mark, x, y, z);
                }
            }
        }
        int n = Math.min(left, Long.bitCount(threats));
        for (int i = 0; i < n; i++) {
            int slot = nextSlot(threats, a.threatCursor);
            a.threatCursor = slot + 1;
            Entry entry = group.slots[slot];
            if (chosenHit != 0 || entry == current || entry == a.assignment || !candidate(a, entry, world)) continue;
            Mark hint = entry.mark;
            Hit hit = a.hitFor(hint.id(), tick);
            if (eligible(a, entry, hit == null ? 0 : hit.version)) {
                double d = distance(hint, x, y, z);
                if (threat == null || a.nextSight[slot] < a.nextSight[threat.slot]
                        || (a.nextSight[slot] == a.nextSight[threat.slot]
                        && better(hint, d, threat.mark, threatDistance))) {
                    threat = entry;
                    threatDistance = d;
                }
            }
        }

        boolean changed = false;
        if (current != null && (threat == null || !a.alternate)) {
            observeCurrent(a, current, world);
            a.alternate = true;
        } else if (threat != null) {
            changed = considerThreat(a, threat, world, state);
            a.alternate = false;
        }
        if (!changed && signalBudget > 0) {
            Entry signal = chooseSignal(a, world, signals, signalBudget, x, y, z);
            if (signal != null && world.accept(a.id, signal.mark)) assign(a, signal, signal.mark);
        }
        if (a.target != null && world.routable(a.id, a.target)) queuePath(a);
    }

    private Entry chooseSignal(Actor a, World world, long slots, int count, double x, double y, double z) {
        Entry best = null;
        double bestDistance = 0;
        boolean onRoute = a.target != null && world.routable(a.id, a.target);
        boolean bestRoutes = false;
        for (int i = 0; i < count; i++) {
            int slot = nextSlot(slots, a.signalCursor);
            a.signalCursor = slot + 1;
            Entry entry = a.group.slots[slot];
            Mark hint = entry.mark;
            if (entry == a.assignment || occupancy(hint) >= world.capacity(hint) || !candidate(a, entry, world)) continue;
            boolean routes = world.routable(a.id, hint);
            // An actionable order beats a passive bearing. Otherwise stick with the held
            // assignment unless the priority actually improves; don't rebalance already busy actors.
            if (a.target != null && (onRoute != routes ? onRoute : hint.priority() <= a.assignment.mark.priority())) continue;
            double d = distance(hint, x, y, z);
            if (best == null || (routes != bestRoutes ? routes : better(hint, d, best.mark, bestDistance))) {
                best = entry;
                bestRoutes = routes;
                bestDistance = d;
            }
        }
        return best;
    }

    private static int nextSlot(long slots, int cursor) {
        long tail = slots & (-1L << cursor);
        return Long.numberOfTrailingZeros(tail != 0 ? tail : slots);
    }

    private boolean candidate(Actor a, Entry e, World world) {
        return tick < e.expires && !e.forgotten && world.valid(a.id, e.mark);
    }

    private void dropInvalid(Actor a, World world) {
        if (a.target == null) return;
        boolean expired = a.target.threat() ? tick >= a.seenUntil : tick >= a.assignment.expires;
        if (expired || a.assignment.forgotten || !world.valid(a.id, a.target)) {
            clear(a);
            world.drop(a.id);
        }
    }

    private boolean eligible(Actor a, Entry entry, long hit) {
        a.touch(entry);
        int slot = entry.slot;
        // Don't hammer an occluded attacker while their new hit is still pending.
        if (tick < a.nextSight[slot]) return false;
        return hit > a.triedHit[slot] || a.decision[slot] == UNTRIED
                || (a.decision[slot] == ACCEPTED && (a.target == null || !a.target.threat()));
    }

    private void observeCurrent(Actor actor, Entry entry, World world) {
        Mark seen = observe(actor, entry.mark, world);
        if (seen != null) {
            actor.target = seen;
            actor.seenUntil = tick + SIGHT_TTL;
        }
    }

    private Mark observe(Actor actor, Mark hint, World world) {
        sights--;
        if (!world.visible(actor.id, hint)) return null;
        Mark seen = world.observation(actor.id, hint);
        return valid(seen) && seen.threat() && seen.id().equals(hint.id()) && world.valid(actor.id, seen) ? seen : null;
    }

    private boolean considerThreat(Actor a, Entry entry, World world, State state) {
        int slot = entry.slot;
        Mark seen = observe(a, entry.mark, world);
        if (seen == null) {
            a.nextSight[slot] = tick + MISSED_SIGHT_PAUSE;
            return false;
        }
        a.nextSight[slot] = tick;
        Hit damage = a.hitFor(seen.id(), tick);
        long hit = damage == null ? 0 : damage.version;
        boolean retaliating = hit > a.triedHit[slot];
        if (a.decision[slot] == UNTRIED || retaliating) {
            // Ranking chooses whom to consider; what the biter is doing determines inertia.
            int chance = switch (state) {
                case FREE -> 90;
                case MOVING -> 40;
                case BREACHING -> 20;
                case BITING -> 10;
            };
            if (retaliating) chance = Math.min(100, chance + damage.bonus);
            long draw = mix(seed ^ ((long) a.id << 32) ^ seen.id().getMostSignificantBits()
                    ^ Long.rotateLeft(seen.id().getLeastSignificantBits(), 19) ^ mix(hit) ^ Long.rotateLeft(mix(entry.episode - 1), 31));
            a.triedHit[slot] = Math.max(a.triedHit[slot], hit);
            if (Long.remainderUnsigned(draw, 100) >= chance) {
                a.decision[slot] = DECLINED;
                return false;
            }
        }
        if (!world.accept(a.id, seen)) {
            a.decision[slot] = DECLINED;
            return false;
        }
        a.decision[slot] = ACCEPTED;
        assign(a, entry, seen);
        return true;
    }

    private boolean better(Mark mark, double distance, Mark other, double otherDistance) {
        if (mark.priority() != other.priority()) return mark.priority() > other.priority();
        int left = occupancy(mark), right = occupancy(other);
        return left != right ? left < right : distance < otherDistance;
    }

    private int occupancy(Mark mark) {
        Occupancy value = assignments(mark).get(mark.id());
        return value == null ? 0 : value.count;
    }

    private Map<UUID, Occupancy> assignments(Mark mark) { return mark.threat() ? players : signals; }

    private void assign(Actor a, Entry entry, Mark mark) {
        clear(a);
        a.target = mark;
        a.assignment = entry;
        a.seenUntil = tick + SIGHT_TTL;
        assignments(mark).computeIfAbsent(mark.id(), ignored -> new Occupancy()).count++;
    }

    private void clear(Actor actor) {
        Mark old = actor.target;
        if (old != null) {
            Map<UUID, Occupancy> assignments = assignments(old);
            Occupancy value = assignments.get(old.id());
            if (--value.count == 0) assignments.remove(old.id());
            actor.target = null;
            actor.assignment = null;
        }
        unlinkPath(actor);
    }

    private void queuePath(Actor a) {
        if (a == pathFirst || a.pathPrev != null) return;
        a.pathPrev = pathLast;
        if (pathLast == null) pathFirst = a;
        else pathLast.pathNext = a;
        pathLast = a;
    }

    private void unlinkPath(Actor a) {
        if (a != pathFirst && a.pathPrev == null) return;
        if (a.pathPrev == null) pathFirst = a.pathNext;
        else a.pathPrev.pathNext = a.pathNext;
        if (a.pathNext == null) pathLast = a.pathPrev;
        else a.pathNext.pathPrev = a.pathPrev;
        a.pathPrev = null;
        a.pathNext = null;
    }

    private void servicePaths(World world) {
        int paths = PATHS;
        for (int i = 0; i < EVALUATIONS && paths > 0 && pathFirst != null; i++) {
            Actor a = pathFirst;
            unlinkPath(a);
            dropInvalid(a, world);
            Mark target = a.target;
            if (target != null && world.routable(a.id, target) && world.ready(a.id)
                    && !locked(world.state(a.id)) && world.needsPath(a.id, target)) {
                paths--;
                world.path(a.id, target);
            }
        }
    }

    private static boolean locked(State state) { return state == State.BREACHING || state == State.BITING; }

    private static boolean valid(Mark mark) {
        return mark != null && mark.id() != null && Double.isFinite(mark.x())
                && Double.isFinite(mark.y()) && Double.isFinite(mark.z());
    }

    private static double distance(Mark mark, double x, double y, double z) {
        double dx = mark.x() - x, dy = mark.y() - y, dz = mark.z() - z;
        return dx * dx + dy * dy + dz * dz;
    }

    private static long mix(long x) {
        x = (x ^ (x >>> 30)) * 0xbf58476d1ce4e5b9L;
        x = (x ^ (x >>> 27)) * 0x94d049bb133111ebL;
        return x ^ (x >>> 31);
    }
}
