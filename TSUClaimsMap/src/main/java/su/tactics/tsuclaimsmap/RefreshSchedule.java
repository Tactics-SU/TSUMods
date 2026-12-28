package su.tactics.tsuclaimsmap;

import java.util.concurrent.atomic.AtomicBoolean;

/** Only signal() can run outside the server thread. Deadlines are server ticks, not wall time. */
final class RefreshSchedule {
    private static final int EVENT_DELAY = 4;
    private static final int WORLD_POLL = 20;
    private static final int FULL_POLL = 200;

    private final AtomicBoolean dirty = new AtomicBoolean();
    private long tick;
    private long eventDue = Long.MAX_VALUE;
    private long fallbackDue = 1;

    void signal() {
        dirty.set(true);
    }

    void advance() {
        tick++;
        if (dirty.getAndSet(false) && eventDue == Long.MAX_VALUE) {
            // Fixed window: repeated events do not prolong it. Read the manager later, not in the callback.
            eventDue = tick + EVENT_DELAY;
        }
    }

    boolean inspectWorlds() {
        return tick % WORLD_POLL == 1 || snapshotDue();
    }

    boolean snapshotDue() {
        return tick >= eventDue || tick >= fallbackDue;
    }

    void reconciled() {
        eventDue = Long.MAX_VALUE;
        fallbackDue = tick + FULL_POLL;
        // Do not clear dirty here: a concurrent signal after advance() is for the next pass.
    }
}
