package su.tactics.tsubiters.waves;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.ServerOpListEntry;
import net.neoforged.neoforge.network.PacketDistributor;
import static su.tactics.tsubiters.waves.SwarmMap.*;

/** Server-thread delivery state. Connection keys are identities, never profile IDs. */
final class SwarmNetwork {
    private record Sent(String dimension, Mode mode, Object series, int tick) {}
    private final Map<Object, Sent> sent = new IdentityHashMap<>();
    private long sequence;

    void forget(Object connection) { sent.remove(connection); }

    void post(MinecraftServer server, WaveRun run, SwarmMapAccess map, Mode configured, int tick, int interval) {
        var players = server.getPlayerList();
        if (players.getPlayers().isEmpty()) return;
        WaveRun source = configured != Mode.OFF && run != null && run.active() && run.inFlight() != 0
                && server.getLevel(run.level.dimension()) == run.level ? run : null;
        var frames = new Frames(source, source == null ? "" : source.window.dimension, mode -> map.snapshot(source, mode, tick));
        for (var player : players.getPlayers()) {
            var listener = player.connection;
            if (listener == null) continue;
            var connection = listener.getConnection();
            if (!connection.isConnected() || !listener.hasChannel(SwarmPayload.TYPE)) {
                forget(connection);
                continue;
            }
            // isOp(profile) alone also accepts integrated owners and allow-commands-for-all.
            ServerOpListEntry entry = configured == Mode.DEBUG ? players.getOps().get(player.getGameProfile()) : null;
            var mode = allowedMode(configured, entry == null ? 0 : entry.getLevel(), entry != null && player.hasPermissions(2));
            var payload = next(connection, player.level().dimension().location().toString(), mode, tick, interval, frames);
            if (payload != null) PacketDistributor.sendToPlayer(player, payload);
        }
    }

    static Mode allowedMode(Mode configured, int explicitOpLevel, boolean canUseCommands) {
        if (configured != Mode.DEBUG) return configured;
        return explicitOpLevel >= 2 && canUseCommands ? Mode.DEBUG : Mode.RELEASE;
    }

    /** Null: keep the previously sent view. An empty payload is a positive, sequenced replacement. */
    SwarmPayload next(Object connection, String dimension, Mode mode, int tick, int interval, Frames frames) {
        var series = mode != Mode.OFF && dimension.equals(frames.dimension) ? frames.series : null;
        var previous = sent.get(connection);
        if (previous != null && previous.mode == mode && previous.dimension.equals(dimension) && previous.series == series
                && (series == null || tick - previous.tick < interval)) return null;
        Frame frame = series == null ? SwarmMapSnapshot.EMPTY : frames.get(mode);
        var result = new SwarmPayload(++sequence, mode, frame);
        sent.put(connection, new Sent(dimension, mode, series, tick));
        return result;
    }

    /** Shared for this tick, lazy by effective (not configured) mode; never read for other dimensions. */
    static final class Frames {
        private final Object series;
        private final String dimension;
        private final Function<Mode, Frame> source;
        private Frame release, debug;

        Frames(Object series, String dimension, Function<Mode, Frame> source) {
            this.series = series;
            this.dimension = dimension;
            this.source = source;
        }

        Frame get(Mode mode) {
            return switch (mode) {
                case OFF -> SwarmMapSnapshot.EMPTY;
                case RELEASE -> release == null ? release = snapshot(mode) : release;
                case DEBUG -> debug == null ? debug = snapshot(mode) : debug;
            };
        }

        private Frame snapshot(Mode mode) {
            var frame = source.apply(mode);
            return dimension.equals(frame.dimension()) && !frame.dots().isEmpty() ? frame : SwarmMapSnapshot.EMPTY;
        }
    }
}
