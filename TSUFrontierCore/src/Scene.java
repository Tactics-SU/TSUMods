package su.tactics.frontier;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Server thread only. No level reference, clock job, persistence or automatic retry. */
final class Scene<P> {
    static final java.util.List<Integer> SIZES = java.util.List.of(50, 75, 100, 150, 200);
    enum Phase { OFF, ARMED, SENDING, ACCEPTED, REFUSED, UNKNOWN }
    record Order<P>(P origin, P deployment, java.util.List<P> consoles, int size) {
        Order {
            Objects.requireNonNull(origin);
            Objects.requireNonNull(deployment);
            consoles = java.util.List.copyOf(consoles);
            if (consoles.isEmpty()) throw new IllegalArgumentException("no station");
            if (!SIZES.contains(size)) throw new IllegalArgumentException("size");
        }
    }
    record Reply(boolean accepted, UUID series, String message) {}
    private Phase phase = Phase.OFF;
    private Order<P> order;
    private Reply reply;
    private long tick = -1;
    private int attempts;

    Phase phase() { return phase; }
    Order<P> order() { return order; }
    boolean arm(Order<P> next) {
        if (phase != Phase.OFF) return false;
        order = Objects.requireNonNull(next);
        phase = Phase.ARMED;
        return true;
    }
    boolean reset() {
        if (phase == Phase.SENDING) return false;
        order = null;
        reply = null;
        tick = -1;
        phase = Phase.OFF;
        return true;
    }
    boolean matches(boolean overworld, P console) {
        return phase == Phase.ARMED && overworld && order.consoles().contains(console);
    }
    boolean pulse(boolean overworld, P console, long now, Supplier<Reply> submit) {
        if (!matches(overworld, console)) return false;
        phase = Phase.SENDING;
        tick = now;
        attempts++;
        try {
            reply = Objects.requireNonNull(submit.get());
            phase = !reply.accepted() ? Phase.REFUSED : reply.series() == null ? Phase.UNKNOWN : Phase.ACCEPTED;
        } finally {
            if (phase == Phase.SENDING) phase = Phase.UNKNOWN;
        }
        return true;
    }
    String status() {
        return "phase="+phase+" attempts="+attempts+" tick="+tick+" order="+order+" result="+reply;
    }
}
