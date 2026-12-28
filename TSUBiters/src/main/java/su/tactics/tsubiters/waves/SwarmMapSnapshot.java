package su.tactics.tsubiters.waves;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import static su.tactics.tsubiters.waves.SwarmMap.*;

/** Plain-data projection and bounded DEBUG history, scoped to one live server series. */
final class SwarmMapSnapshot {
    static final Frame EMPTY = new Frame("", List.of());
    static final int TRAIL_LIMIT = 32;
    private static final double MOTION_EPS = .01, TRAIL_STEP = .5, MAX_STEP = 2;

    private final Map<Integer, Track> tracks = new HashMap<>();
    private Object series;
    private String dimension = "";

    void scope(Mode mode, Object run, String world) {
        Object next = mode == Mode.DEBUG ? run : null;
        if (series != next || !dimension.equals(world)) tracks.clear();
        series = next;
        dimension = world;
    }

    void remove(int wave) { tracks.remove(wave); }

    static Frame release(String dimension, List<Point> centers) {
        var dots = new LinkedHashSet<Point>();
        for (Point center : centers) dots.add(new Point(chunkCenter(center.x()), chunkCenter(center.z())));
        return new Frame(dimension, dots.stream().map(point -> new Dot(point, null)).toList());
    }

    private static double chunkCenter(double position) { return Math.floor(position / 16) * 16 + 8; }

    record Motion(Point direction, List<Point> trail) {}
    private static final Motion NO_MOTION = new Motion(null, List.of());

    void observe(int wave, long tick, List<Member> members, Point center, boolean complete) {
        if (!complete) remove(wave);
        else tracks.computeIfAbsent(wave, ignored -> new Track()).observe(tick, members, center);
    }

    Motion motion(int wave) {
        Track track = tracks.get(wave);
        return track == null ? NO_MOTION : track.motion();
    }

    private static final class Track {
        private final ArrayDeque<Point> trail = new ArrayDeque<>();
        private long previousTick = Long.MIN_VALUE;
        private List<Member> previousMembers = List.of();
        private Point previousCenter, direction;

        void observe(long tick, List<Member> members, Point center) {
            if (previousTick == tick && previousMembers.equals(members) && previousCenter.equals(center)) return;
            boolean continuous = previousTick == tick - 1 && sameGroup(members);
            if (continuous) {
                double dx = center.x() - previousCenter.x(), dz = center.z() - previousCenter.z();
                double distance = Math.hypot(dx, dz);
                direction = distance >= MOTION_EPS ? new Point(dx / distance, dz / distance) : null;
            } else {
                trail.clear();
                direction = null;
            }
            if (trail.isEmpty() || distance(trail.getLast(), center) >= TRAIL_STEP) {
                // Leave room for the latest observed center even when it falls between retained samples.
                if (trail.size() == TRAIL_LIMIT - 1) trail.removeFirst();
                trail.addLast(center);
            }
            previousTick = tick;
            previousMembers = List.copyOf(members);
            previousCenter = center;
        }

        private boolean sameGroup(List<Member> members) {
            if (previousMembers.size() != members.size()) return false;
            for (int i = 0; i < members.size(); i++) {
                Member a = previousMembers.get(i), b = members.get(i);
                if (a.number() != b.number() || a.leader() != b.leader()
                        || distance(a.position(), b.position()) > MAX_STEP) return false;
            }
            return true;
        }

        private Motion motion() {
            if (Objects.equals(trail.getLast(), previousCenter)) return new Motion(direction, List.copyOf(trail));
            var points = new ArrayList<>(trail);
            points.add(previousCenter);
            return new Motion(direction, List.copyOf(points));
        }

        private static double distance(Point a, Point b) {
            return Math.hypot(a.x() - b.x(), a.z() - b.z());
        }
    }
}
