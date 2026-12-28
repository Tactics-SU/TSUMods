package su.tactics.tsubiters;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** FIFO of requests, not a route cache. Accessed only by the owning server thread. */
final class MainThreadRouteQueue<K, R> {
    enum Cause { STROLL, BITE_START, BITE_REPLAN }
    enum State { PENDING, READY, FAILED, CANCELLED }
    enum Cancel { STALE, STOP, SUPERSEDED, TIMEOUT, CAPACITY, CONFLICT, SHUTDOWN }

    static final class Ticket<R> {
        State state = State.PENDING;
        R result;
        Cancel cancellation;
    }

    private record Job<R>(Cause cause, Object intent, long tick, BooleanSupplier valid,
                          Supplier<R> compute, Ticket<R> ticket) {}

    private final LinkedHashMap<K, Job<R>> pending = new LinkedHashMap<>();
    private final int capacity, perTick, maxWait;
    private final long nanosPerTick;
    private final LongSupplier nanoTime;
    private final long[] submitted = new long[Cause.values().length];
    private final long[] served = new long[submitted.length];
    private final long[] failed = new long[submitted.length];
    private final long[] cancelled = new long[Cancel.values().length];
    private final long[] servedWait, cancelledWait;
    private long deduplicated, declined, workNs;
    private Cause inService;

    MainThreadRouteQueue(int capacity, int perTick, int maxWait, long nanosPerTick, LongSupplier nanoTime) {
        if (capacity < 1 || perTick < 1 || maxWait < 1 || nanosPerTick < 1) throw new IllegalArgumentException();
        this.capacity = capacity;
        this.perTick = perTick;
        this.maxWait = maxWait;
        this.nanosPerTick = nanosPerTick;
        this.nanoTime = nanoTime;
        servedWait = new long[maxWait + 1];
        cancelledWait = new long[maxWait + 1];
    }

    Ticket<R> submit(K key, Cause cause, Object intent, long tick, BooleanSupplier valid, Supplier<R> compute) {
        Job<R> old = pending.get(key);
        if (old != null && !old.valid.getAsBoolean()) {
            cancel(key, old.ticket, Cancel.STALE, tick);
            old = null;
        }
        if (old != null && old.cause == cause && old.intent.equals(intent)) {
            deduplicated++;
            return old.ticket;
        }
        var ticket = new Ticket<R>();
        if (old != null && cause == Cause.STROLL && old.cause != Cause.STROLL) {
            declined++;
            finishCancellation(ticket, Cancel.CONFLICT);
            return ticket;
        }
        if (old == null && pending.size() == capacity) {
            declined++;
            finishCancellation(ticket, Cancel.CAPACITY);
            return ticket;
        }
        if (old != null) cancel(key, old.ticket, Cancel.SUPERSEDED, tick);
        submitted[cause.ordinal()]++;
        // A changed intent is genuinely a new request and goes to the tail.
        pending.put(key, new Job<>(cause, intent, tick, valid, compute, ticket));
        return ticket;
    }

    boolean cancel(K key, Ticket<R> ticket, Cancel reason, long tick) {
        Job<R> job = pending.get(key);
        if (job == null || job.ticket != ticket) return false;
        pending.remove(key);
        cancelJob(job, reason, tick);
        return true;
    }

    void cancel(K key, Cancel reason, long tick) {
        Job<R> job = pending.remove(key);
        if (job != null) cancelJob(job, reason, tick);
    }

    void close(long tick) {
        for (Job<R> job : pending.values()) cancelJob(job, Cancel.SHUTDOWN, tick);
        pending.clear();
    }

    void service(long tick) {
        long start = nanoTime.getAsLong();
        int count = 0;
        // Expiry is monotone in this FIFO, so there is no O(N) scan outside the bounded search loop.
        while (!pending.isEmpty()) {
            var head = pending.firstEntry();
            Job<R> job = head.getValue();
            if (tick - job.tick < maxWait) break;
            pending.pollFirstEntry();
            cancelJob(job, Cancel.TIMEOUT, tick);
        }
        while (!pending.isEmpty() && count < perTick && (count == 0 || nanoTime.getAsLong() - start < nanosPerTick)) {
            Job<R> job = pending.pollFirstEntry().getValue();
            count++;
            if (!job.valid.getAsBoolean()) {
                cancelJob(job, Cancel.STALE, tick);
                continue;
            }
            long before = nanoTime.getAsLong();
            inService = job.cause;
            try {
                R result = job.compute.get();
                job.ticket.result = result;
                job.ticket.state = result != null ? State.READY : State.FAILED;
                if (result == null) failed[job.cause.ordinal()]++;
                served[job.cause.ordinal()]++;
                servedWait[waitIndex(job, tick)]++;
            } finally {
                inService = null;
                workNs += nanoTime.getAsLong() - before;
            }
        }
    }

    private int waitIndex(Job<R> job, long tick) { return (int) Math.max(0, Math.min(maxWait, tick - job.tick)); }

    private static void finishCancellation(Ticket<?> ticket, Cancel reason) {
        ticket.state = State.CANCELLED;
        ticket.cancellation = reason;
    }

    private void cancelJob(Job<R> job, Cancel reason, long tick) {
        finishCancellation(job.ticket, reason);
        cancelled[reason.ordinal()]++;
        cancelledWait[waitIndex(job, tick)]++;
    }

    Cause currentCause() { return inService; }

    /** Values are monotone (except pending); use paired trial-boundary snapshots to isolate a cohort. */
    String ledger() {
        var rows = new ArrayList<String>();
        long sub = Arrays.stream(submitted).sum(), srv = Arrays.stream(served).sum(), can = Arrays.stream(cancelled).sum();
        if (sub != srv + can + pending.size()) throw new IllegalStateException("queue accounting diverged");
        rows.add("submitted=" + sub); rows.add("served=" + srv); rows.add("cancelled=" + can);
        rows.add("pending=" + pending.size()); rows.add("deduplicated=" + deduplicated); rows.add("declined=" + declined);
        rows.add("work_ns=" + workNs);
        for (Cause c : Cause.values()) {
            int i = c.ordinal();
            rows.add("submitted_" + c + "=" + submitted[i]);
            rows.add("served_" + c + "=" + served[i]);
            rows.add("failed_" + c + "=" + failed[i]);
        }
        for (Cancel c : Cancel.values()) rows.add("cancel_" + c + "=" + cancelled[c.ordinal()]);
        rows.add("served_wait=" + Arrays.toString(servedWait));
        rows.add("cancelled_wait=" + Arrays.toString(cancelledWait));
        return String.join("\n", rows) + "\n";
    }
}
