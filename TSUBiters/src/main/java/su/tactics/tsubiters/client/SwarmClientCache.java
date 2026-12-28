package su.tactics.tsubiters.client;

import su.tactics.tsubiters.waves.SwarmMap.Mode;
import su.tactics.tsubiters.waves.SwarmPayload;

/** Client main thread only. The session token is the identity of the current PLAY listener. */
final class SwarmClientCache<S> {
    private S session;
    private String dimension;
    private long sequence;
    private SwarmPayload current;

    void login(S next, String world) {
        if (next == null) return;
        if (session != next) sequence = 0;
        session = next;
        changeLevel(next, world);
    }

    void logout(S leaving) {
        if (leaving != null && leaving != session) return;
        current = null;
        dimension = null;
        session = null;
        sequence = 0;
    }

    void changeLevel(S source, String world) {
        if (source == null || source != session) return;
        dimension = world;
        current = null;
        // Respawn/dimension change does not start a new sequence on the same connection.
    }

    void accept(S source, SwarmPayload payload) {
        if (source == null || source != session || payload.sequence() <= sequence) return;
        sequence = payload.sequence();
        var frame = payload.frame();
        current = payload.mode() != Mode.OFF && frame.dimension().equals(dimension) && !frame.dots().isEmpty()
                ? payload : null;
    }

    SwarmPayload visible(S source, String world, String mapDimension) {
        return current != null && source == session && dimension.equals(world) && dimension.equals(mapDimension)
                ? current : null;
    }
}
