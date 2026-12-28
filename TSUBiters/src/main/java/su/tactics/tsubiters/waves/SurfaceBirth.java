package su.tactics.tsubiters.waves;

import java.util.Objects;
import java.util.function.Supplier;

/** Server-thread state of the deferred first birth. The owning run manages tickets and metrics. */
final class SurfaceBirth {
    enum State { WAITING, BORN, REFUSED, CANCELED }
    record Probe(boolean ready, String detail) {}
    record Update(State state, String detail) {}

    private final long orderedTick;
    private final int waitLimit;
    private Update update = new Update(State.WAITING, "AWAITING_STAGING");
    private long lastStep;

    static boolean defer(boolean surfaceOrder, boolean physical, String startCheck) {
        return surfaceOrder && physical && ("UNKNOWN".equals(startCheck) || "NOT_TICKING".equals(startCheck));
    }

    SurfaceBirth(long orderedTick, int waitLimit) {
        if (waitLimit <= 0) throw new IllegalArgumentException("positive first birth wait limit required");
        this.orderedTick = this.lastStep = orderedTick;
        this.waitLimit = waitLimit;
    }

    boolean pending() { return update.state() == State.WAITING; }
    String status() { return update.state() + " (" + update.detail() + ")"; }

    Update step(long tick, Supplier<Probe> reconcile, Supplier<String> validateAndSpawn) {
        if (!pending() || tick <= lastStep) return update;
        lastStep = tick;
        if (tick - orderedTick >= waitLimit)
            return update = new Update(State.REFUSED, "TIMEOUT: " + update.detail());

        String phase = "STAGING_EXCEPTION";
        try {
            var proof = reconcile.get();
            if (!pending()) return update;
            if (!proof.ready()) return update = new Update(State.WAITING, proof.detail());
            phase = "VALIDATION_OR_SPAWN_EXCEPTION";
            String failure = validateAndSpawn.get();
            if (!pending()) return update;
            return update = failure == null ? new Update(State.BORN, "STAGING_READY") : new Update(State.REFUSED, failure);
        } catch (RuntimeException error) {
            cancel(phase);
            throw error;
        }
    }

    boolean cancel(String reason) {
        if (!pending()) return false;
        update = new Update(State.CANCELED, Objects.requireNonNull(reason));
        return true;
    }
}
