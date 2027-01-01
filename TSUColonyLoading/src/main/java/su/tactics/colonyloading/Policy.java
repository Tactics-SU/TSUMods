package su.tactics.colonyloading;

import java.util.*;
import java.util.function.Predicate;

/** No Minecraft dependencies: tick clock, admission and issuance are deterministic. */
final class Policy {
    enum Role { OWNER, OFFICER, FRIEND, OTHER }
    enum Status { OFF, WAITING, LOADING, ACTIVE, GRACE, LIMITED, ERROR }

    static boolean accepts(String minimum, Role role) {
        return switch (minimum) {
            case "owner" -> role == Role.OWNER;
            case "officer" -> role == Role.OWNER || role == Role.OFFICER;
            case "friend" -> role == Role.OWNER || role == Role.OFFICER || role == Role.FRIEND;
            default -> false;
        };
    }

    interface Backend {
        boolean nativeTicket(long pos);
        void finishHandoff(long pos);
        void add(long pos);
        void remove(long pos);
        boolean ready(long pos);
    }

    static final class Lease {
        final Backend backend;
        long revision = java.util.concurrent.ThreadLocalRandom.current().nextLong();
        final Set<Long> owned = new HashSet<>();
        final Set<Long> pending = new LinkedHashSet<>();
        // MineColonies has relinquished these, but their physical tickets still
        // cover the chunk until our round-robin turn. No extra issuance budget.
        final Set<Long> handoffs = new LinkedHashSet<>();
        Set<Long> territory = Set.of();
        private Set<UUID> witnesses = Set.of();
        private long until = -1;
        boolean admitted;
        int online, ready, covered;
        Status status = Status.OFF;
        String reason = "";

        Lease(Backend backend) { this.backend = backend; }

        // A missing UUID starts grace only if it still has permission. Never start a
        // new request on behalf of someone who left while waiting for capacity.
        boolean present(long now, int grace, Set<UUID> onlinePlayers, Predicate<UUID> allowed) {
            Set<UUID> qualified = new HashSet<>();
            for (UUID id : onlinePlayers) if (allowed.test(id)) qualified.add(id);
            online = qualified.size();
            if (online > 0) {
                witnesses = qualified;
                until = -1;
                return true;
            }
            if (!admitted || grace == 0 || witnesses.stream().noneMatch(allowed)) return false;
            if (until < 0) until = now + grace;
            return now < until;
        }

        boolean beginHandoff(long pos) {
            return admitted && territory.contains(pos) && !owned.contains(pos) && handoffs.add(pos);
        }

        void nativeAdded(long pos) {
            if (!backend.nativeTicket(pos)) return;
            // Re-registration uses the very same native key. Do not remove it.
            handoffs.remove(pos);
            pending.remove(pos);
            if (owned.contains(pos)) {
                backend.remove(pos);
                owned.remove(pos);
            }
        }

        private boolean finish(long pos) {
            if (!backend.nativeTicket(pos)) backend.finishHandoff(pos);
            return true;
        }

        void release(Status next, String why) {
            admitted = false;
            pending.clear();
            witnesses = Set.of();
            until = -1;
            ready = covered = 0;
            status = next;
            reason = why;
            handoffs.removeIf(this::finish);
            owned.removeIf(pos -> { backend.remove(pos); return true; });
        }

        void reconcile() {
            owned.removeIf(pos -> {
                if (territory.contains(pos) && !backend.nativeTicket(pos)) return false;
                backend.remove(pos);
                return true;
            });
            handoffs.removeIf(pos -> backend.nativeTicket(pos) || (!territory.contains(pos) && finish(pos)));
            pending.clear();
            pending.addAll(handoffs);
            for (long pos : territory) {
                if (!owned.contains(pos) && !backend.nativeTicket(pos)) pending.add(pos);
            }
            measure();
        }

        boolean issue() {
            var it = pending.iterator();
            while (it.hasNext()) {
                long pos = it.next();
                it.remove();
                if (backend.nativeTicket(pos)) {
                    handoffs.remove(pos);
                    continue;
                }
                backend.add(pos);
                owned.add(pos);
                // The replacement is installed before the expiring ticket leaves.
                if (handoffs.contains(pos)) {
                    finish(pos);
                    handoffs.remove(pos);
                }
                return true;
            }
            return false;
        }

        void measure() {
            ready = covered = 0;
            for (long pos : territory) {
                if (!owned.contains(pos) && !handoffs.contains(pos) && !backend.nativeTicket(pos)) continue;
                covered++;
                if (backend.ready(pos)) ready++;
            }
            status = online == 0 ? Status.GRACE : ready == territory.size() ? Status.ACTIVE : Status.LOADING;
            reason = "";
        }
    }

    private final Set<Lease> requests = new LinkedHashSet<>();
    private final Deque<Lease> rotation = new ArrayDeque<>();

    void cancel(Lease l, Status status, String reason) {
        requests.remove(l);
        rotation.remove(l);
        l.release(status, reason);
    }

    void request(Lease l) { requests.add(l); }

    // Reserve the entire territory (including native coverage) before issuing any
    // tickets. An impossible request must not block smaller colonies forever.
    void allocate(int individual, int global, boolean refresh) {
        long reserved = 0;
        boolean waiting = false;
        for (Lease l : requests) {
            int n = l.territory.size();
            if (n == 0 || (individual > 0 && n > individual) || (global > 0 && n > global)) {
                rotation.remove(l);
                l.release(Status.LIMITED, n == 0 ? "no territory" : "territory exceeds quota");
            } else if (waiting || (global > 0 && reserved + n > global)) {
                waiting = true;
                rotation.remove(l);
                l.release(Status.LIMITED, "global queue");
            } else {
                reserved += n;
                if (!l.admitted || refresh) l.reconcile();
                l.admitted = true;
                if (!l.pending.isEmpty() && !rotation.contains(l)) rotation.addLast(l);
            }
        }
    }

    int tick(int budget) {
        int issued = 0;
        while (issued < budget && !rotation.isEmpty()) {
            Lease l = rotation.removeFirst();
            if (l.issue()) issued++;
            if (!l.pending.isEmpty()) rotation.addLast(l);
        }
        return issued;
    }
}
