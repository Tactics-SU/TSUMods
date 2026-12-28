package su.tactics.tsubiters.waves;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import su.tactics.tsubiters.HordeMarchChunks.Chunk;

/** Observational only: retains pending intervals, never decides to admit, load or cancel a game chunk. */
final class ChunkReadiness {
    enum Kind { WINDOW_DEMAND, REGION_TICKET }
    enum Event { REQUEST, REQUEST_READY, REQUEST_CANCELED }
    record Request(long id, Kind kind, Chunk chunk, long tick, long nanos) {}
    record Update(Request request, Event event, long tick, Long elapsedTicks, Long elapsedNs, String reason) {}

    private static final class State {
        final Map<Chunk, Request> pending = new HashMap<>();
        final WaveMetrics.Durations readyTicks = new WaveMetrics.Durations(), readyNs = new WaveMetrics.Durations();
        final Map<String, Long> cancelReasons = new LinkedHashMap<>();
        long requested, canceled;
        Map<String, Object> summary() {
            return Map.of("requested", requested, "ready", readyTicks.count, "canceled", canceled, "pending", pending.size(),
                    "readyLatencyTicks", readyTicks.summary(), "readyLatencyNs", readyNs.summary(), "cancelReasons", Map.copyOf(cancelReasons));
        }
    }

    private final Map<Kind, State> byKind = new EnumMap<>(Kind.class);
    private long nextId;
    ChunkReadiness() { for (Kind kind : Kind.values()) byKind.put(kind, new State()); }

    void demand(Set<Chunk> oldDesired, Set<Chunk> desired, long tick, long nanos, Consumer<Update> sink) {
        for (Chunk cell : oldDesired) if (!desired.contains(cell)) {
            var update = cancel(Kind.WINDOW_DEMAND, cell, tick, nanos, "WINDOW_WITHDRAWN_BEFORE_READY");
            if (update != null) sink.accept(update);
        }
        for (Chunk cell : desired) if (!oldDesired.contains(cell)) sink.accept(begin(Kind.WINDOW_DEMAND, cell, tick, nanos));
    }

    Update begin(Kind kind, Chunk cell, long tick, long nanos) {
        var state = byKind.get(kind);
        var request = new Request(++nextId, kind, cell, tick, nanos);
        state.pending.put(cell, request);
        state.requested++;
        return new Update(request, Event.REQUEST, tick, null, null, null);
    }

    boolean awaiting(Chunk cell) {
        return byKind.get(Kind.WINDOW_DEMAND).pending.containsKey(cell) || byKind.get(Kind.REGION_TICKET).pending.containsKey(cell);
    }

    void ready(Chunk cell, long tick, long nanos, Consumer<Update> sink) {
        byKind.forEach((kind, state) -> {
            var req = state.pending.remove(cell);
            if (req == null) return;
            var update = terminal(req, Event.REQUEST_READY, tick, nanos, "OWNED_AND_ENTITY_READY_POST");
            state.readyTicks.add(update.elapsedTicks());
            state.readyNs.add(update.elapsedNs());
            sink.accept(update);
        });
    }

    Update cancel(Kind kind, Chunk cell, long tick, long nanos, String reason) {
        var state = byKind.get(kind);
        var request = state.pending.remove(cell);
        return request == null ? null : canceled(state, request, tick, nanos, reason);
    }

    void close(long tick, long nanos, String reason, Consumer<Update> sink) {
        byKind.forEach((kind, state) -> {
            state.pending.values().forEach(req -> sink.accept(canceled(state, req, tick, nanos, reason)));
            state.pending.clear();
        });
    }

    private static Update canceled(State state, Request request, long tick, long nanos, String reason) {
        state.canceled++;
        state.cancelReasons.merge(reason, 1L, Long::sum);
        return terminal(request, Event.REQUEST_CANCELED, tick, nanos, reason);
    }

    private static Update terminal(Request request, Event event, long tick, long nanos, String reason) {
        return new Update(request, event, tick, tick - request.tick(), nanos - request.nanos(), reason);
    }

    Map<String, Object> summary() {
        var out = new LinkedHashMap<String, Object>();
        byKind.forEach((kind, state) -> out.put(kind.name(), state.summary()));
        return out;
    }
}
