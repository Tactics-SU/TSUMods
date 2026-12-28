package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import static su.tactics.tsubiters.waves.SwarmMap.*;

/** Exercises the production map projection/history without loading a world or running the loader. */
public final class SwarmMapOffline {
    private static final String WORLD = "minecraft:overworld";

    public static void main(String[] args) {
        eq(List.of(Mode.OFF, Mode.RELEASE, Mode.DEBUG), Arrays.asList(Mode.values()));
        eq(Mode.OFF, SwarmMap.mode());
        eq(20, SwarmMap.intervalTicks());
        eq(new Frame("", List.of()), SwarmMapSnapshot.EMPTY);
        release();
        reset();
        motion();
        immutable();
        System.out.println("SwarmMapOffline PASS: unloaded config, negative chunk boundaries, release coalescing, "
                + "mode/series/dimension/composition/leader resets, actual bounded motion, immutable records");
    }

    private static void release() {
        var release = SwarmMapSnapshot.release(WORLD, List.of(new Point(-.01, -16), new Point(-15, -15),
                new Point(-16.01, 0), new Point(15.999, -0.0), new Point(16, 16)));
        eq(new Frame(WORLD, List.of(new Dot(new Point(-8, -8), null), new Dot(new Point(-24, 8), null),
                new Dot(new Point(8, 8), null), new Dot(new Point(24, 24), null))), release);
    }

    private static void reset() {
        var history = new SwarmMapSnapshot();
        var run = new Object();
        history.scope(Mode.OFF, run, WORLD);
        history.scope(Mode.DEBUG, run, WORLD);
        observe(history, 0, true, member(1, 0, 0, true), member(2, 2, 0, false));
        eq(null, history.motion(1).direction());
        observe(history, 1, true, member(1, .5, 0, true), member(2, 2.5, 0, false));
        eq(new Point(1, 0), history.motion(1).direction());
        observe(history, 2, true, member(1, .5, 0, true)); // dead tail must not move the arrow west
        eq(null, history.motion(1).direction());
        eq(List.of(new Point(.5, 0)), history.motion(1).trail());
        observe(history, 3, true, member(1, .75, .5, false)); // vacancy is a leader change too
        eq(null, history.motion(1).direction());
        eq(List.of(new Point(.75, .5)), history.motion(1).trail());

        history.scope(Mode.RELEASE, run, WORLD);
        eq(List.of(), history.motion(1).trail());
        history.scope(Mode.DEBUG, run, WORLD);
        observe(history, 4, true, member(1, 1, 0, true));
        eq(null, history.motion(1).direction());
        history.scope(Mode.OFF, null, "");
        eq(List.of(), history.motion(1).trail());
        history.scope(Mode.DEBUG, run, WORLD);
        observe(history, 5, true, member(1, 1.5, 0, true));
        history.scope(Mode.DEBUG, run, "minecraft:the_nether");
        eq(List.of(), history.motion(1).trail());
        observe(history, 6, true, member(1, 2, 0, true));
        history.scope(Mode.DEBUG, new Object(), "minecraft:the_nether");
        eq(List.of(), history.motion(1).trail());
        observe(history, 7, true, member(1, 2.5, 0, true));
        history.remove(1);
        eq(List.of(), history.motion(1).trail());
    }

    private static void motion() {
        var history = new SwarmMapSnapshot();
        history.scope(Mode.DEBUG, new Object(), WORLD);
        observe(history, 0, true, member(1, 0, 0, true));
        observe(history, 1, true, member(1, .3, -.4, true));
        eq(new Point(.6, -.8), history.motion(1).direction());
        var moved = history.motion(1);
        observe(history, 1, true, member(1, .3, -.4, true)); // second read on the same tick
        eq(moved, history.motion(1));
        observe(history, 2, true, member(1, .3, -.4, true)); // stopped: do not retain the last arrow
        eq(null, history.motion(1).direction());
        observe(history, 3, false, member(1, .3, -.4, true)); // no fresh POST
        eq(List.of(), history.motion(1).trail());
        observe(history, 4, true, member(1, 1, 0, true));
        eq(null, history.motion(1).direction());
        observe(history, 6, true, member(1, 1.5, 0, true)); // discontinuous ticks
        eq(List.of(new Point(1.5, 0)), history.motion(1).trail());
        eq(null, history.motion(1).direction());
        observe(history, 7, true, member(1, 100, 0, true)); // discontinuous spatial jump
        eq(List.of(new Point(100, 0)), history.motion(1).trail());
        eq(null, history.motion(1).direction());
        for (int tick = 8; tick <= 180; tick++) observe(history, tick, true, member(1, 100 + (tick - 7) * .25, 0, true));
        var trail = history.motion(1).trail();
        check(trail.size() <= SwarmMapSnapshot.TRAIL_LIMIT && trail.size() > 2, "trail bound");
        eq(new Point(143.25, 0), trail.getLast());
        for (var point : trail) {
            check(point.z() == 0 && point.x() > 100 && point.x() <= 143.25
                    && point.x() * 4 == Math.floor(point.x() * 4), "every trail vertex was actually sampled: " + point);
        }
    }

    private static void immutable() {
        var members = new ArrayList<>(List.of(member(1, .5, -2.25, true)));
        var points = new ArrayList<>(List.of(new Point(.5, -2.25)));
        var debug = new Debug(1, members, 2, 3, "Поход", null, points, null);
        var dots = new ArrayList<>(List.of(new Dot(points.getFirst(), debug)));
        var frame = new Frame(WORLD, dots);
        members.clear(); points.clear(); dots.clear();
        eq(1, frame.dots().size());
        eq(1, frame.dots().getFirst().debug().members().size());
        eq(List.of(new Point(.5, -2.25)), frame.dots().getFirst().debug().trail());
        try {
            frame.dots().clear();
            throw new AssertionError("frame was mutable");
        } catch (UnsupportedOperationException expected) { }
    }

    private static Member member(int slot, double x, double z, boolean leader) {
        return new Member(slot, new Point(x, z), leader, false);
    }

    private static void observe(SwarmMapSnapshot history, long tick, boolean complete, Member... members) {
        double x = 0, z = 0;
        for (var m : members) { x += m.position().x(); z += m.position().z(); }
        history.observe(1, tick, List.of(members), new Point(x / members.length, z / members.length), complete);
    }

    private static void eq(Object expected, Object actual) {
        check(Objects.equals(expected, actual), "expected " + expected + ", got " + actual);
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
}
