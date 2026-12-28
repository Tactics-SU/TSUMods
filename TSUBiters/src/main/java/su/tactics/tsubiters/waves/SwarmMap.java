package su.tactics.tsubiters.waves;

import java.util.List;
import java.util.Objects;
import net.minecraft.server.MinecraftServer;
import su.tactics.tsubiters.NavigationConfig;

/** Server-only map view of the current ordered series. No world access from the returned values. */
public final class SwarmMap {
    public enum Mode { OFF, RELEASE, DEBUG }

    public record Point(double x, double z) {}
    public record Member(int number, Point position, boolean leader, boolean lagging) {
        public Member { Objects.requireNonNull(position); }
    }
    public record Debug(int wave, List<Member> members, int dead, int lost, String state,
                        Point direction, List<Point> trail, Point breach) {
        public Debug {
            members = List.copyOf(members);
            Objects.requireNonNull(state);
            trail = List.copyOf(trail);
        }
    }
    public record Dot(Point center, Debug debug) {
        public Dot { Objects.requireNonNull(center); }
    }
    public record Frame(String dimension, List<Dot> dots) {
        public Frame {
            Objects.requireNonNull(dimension);
            dots = List.copyOf(dots);
        }
    }

    private SwarmMap() {}

    public static Mode mode() { return NavigationConfig.squaremapMode(); }
    public static int intervalTicks() { return NavigationConfig.squaremapIntervalTicks(); }

    /** Call on the server thread at the configured interval, or when invalidating the map view. */
    public static Frame snapshot(MinecraftServer server) {
        return server.isSameThread() ? Waves.mapSnapshot(server) : SwarmMapSnapshot.EMPTY;
    }
}
