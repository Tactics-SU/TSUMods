package su.tactics.tsubiters.waves;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.HordeMarchChunks.March;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;

public final class WaveWidthOffline {
    private static final int Y = -60;
    private static final double BODY = 1, HEIGHT = SurfaceSweep.SMALL_HEIGHT;
    private static final List<BlockPos> ARCHIVE = List.of(p(1160, 1032), p(1154, 1032), p(1148, 1032),
            p(1142, 1032), p(1136, 1032));
    // N17 4f4b6992, exact NO_FORWARD_AIM t5452, cursor 1 / frontier 2.
    private static final Vec3 OVERSHOOT = new Vec3(1148.3846778186594, Y, 1036.0332416601805);

    private static void need(boolean yes, String message) { if (!yes) throw new AssertionError(message); }
    private static boolean near(double a, double b) { return Math.abs(a - b) < 1e-8; }
    private static BlockPos p(int x, int z) { return new BlockPos(x, Y, z); }

    private static WaveFlow.Frame frame(List<BlockPos> points, int cursor, Vec3 pose, int size, int published) {
        return JourneyRoute.surfaceFrame(points.stream().map(FlatTerrain::cell).toList(), points, cursor, pose, size, published);
    }

    private static final class Ground implements SurfaceSweep.Access {
        AABB obstacle;
        BlockPos unknown;

        public SurfaceSweep.Column column(int x, int z) {
            return unknown != null && x == unknown.getX() && z == unknown.getZ() ? SurfaceSweep.Column.refuse(Check.UNKNOWN)
                    : new SurfaceSweep.Column(Check.OK, Y, 4);
        }
        public boolean border(double minX, double minZ, double maxX, double maxZ) { return true; }
        public Check body(double half, double base, double top, Vec3 from, Vec3 to) {
            return obstacle != null && SurfaceSweep.intersects(half, base, top, from, to, obstacle) ? Check.BLOCKED : Check.OK;
        }
        WaveFlow.Result flow(Vec3... points) {
            for (int i = 1; i < points.length; ++i) {
                var check = SurfaceSweep.span(this, BODY / 2, HEIGHT, points[i - 1], points[i], null, i - 1, i);
                if (check != Check.OK) return new WaveFlow.Result(check, null);
            }
            return new WaveFlow.Result(Check.OK, null);
        }
    }

    private static void width() {
        need(near(WaveFlow.surfaceHalfWidth(1), 2.7) && near(WaveFlow.surfaceHalfWidth(10), 2.7), "old allowance through 10");
        need(Math.abs(WaveFlow.surfaceHalfWidth(50) - 3.6) < .15, "50 width");
        need(Math.abs(WaveFlow.surfaceHalfWidth(100) - 4.5) < .10, "100 width");
        need(Math.abs(WaveFlow.surfaceHalfWidth(200) - 5.5) < .10, "200 width");
        for (int n = 2; n <= 300; ++n)
            need(WaveFlow.surfaceHalfWidth(n - 1) <= WaveFlow.surfaceHalfWidth(n) && WaveFlow.surfaceHalfWidth(n) <= 6,
                    "monotone capped envelope");
        need(WaveFlow.surfaceHalfWidth(10_000) == 6, "hard cap");
        var f = frame(ARCHIVE, 1, OVERSHOOT, 200, 3);
        need(near(f.halfWidth(), WaveFlow.surfaceHalfWidth(200)) && near(f.laneLimit() + .30, f.halfWidth()),
                "the steering lane and pass margin partition the same envelope");
        need(f.passed(f.at(f.gate(), f.halfWidth() - .001), BODY)
                && !f.passed(f.at(f.gate(), f.halfWidth() + .001), BODY), "bounded gate width");
    }

    private static void rejoin() {
        var ground = new Ground();
        var legacy = frame(ARCHIVE, 1, OVERSHOOT, 10, 3);
        need(new WaveFlow.State().plan(legacy, 1, 1, OVERSHOOT, List.of(), BODY, ground::flow, true).wanted() == null,
                "small group keeps the old frame");
        for (int size : new int[]{50, 100, 200}) {
            // Include displacements wider than the target group envelope, on both sides of the axis.
            Vec3 pose = size == 200 ? OVERSHOOT : OVERSHOOT.add(0, 0, size == 50 ? -8.1 : 1.05);
            var state = new WaveFlow.State();
            var f = frame(ARCHIVE, 1, pose, size, 3);
            need(near(f.end(), 18) && near(f.gate(), 6), "first forward published point, same old cursor");
            boolean crossed = false;
            for (int tick = 1; tick <= 25 && !crossed; ++tick) {
                f = frame(ARCHIVE, 1, pose, size, 3);
                var plan = state.plan(f, 1, 1, pose, List.of(), BODY, ground::flow, true);
                var aim = plan.wanted();
                // Adding the lane offset to a world coordinate and subtracting the origin rounds at world scale.
                double ulp = Math.ulp(Math.max(Math.abs(f.start().x), Math.abs(f.start().z)));
                need(aim != null && f.along(aim) > f.along(pose) && f.along(aim) <= f.end()
                        && Math.abs(f.side(aim)) <= f.laneLimit() + ulp, "checked forward aim towards the lane, never backwards");
                Vec3 movement = aim.subtract(pose);
                Vec3 next = pose.add(movement.scale(Math.min(.18 / movement.length(), 1)));
                need(ground.flow(pose, next).check() == Check.OK, "physical substep fits the surface");
                state.commanded = plan.frame();
                state.observe(tick, true, true, pose, next, aim, BODY);
                crossed = state.crossed;
                pose = next;
            }
            need(crossed && near(f.along(f.crossSection(pose)), f.along(pose)), "return in the current cross-section");
        }
    }

    private static void limits() {
        var ground = new Ground();
        for (List<BlockPos> route : List.of(ARCHIVE, ARCHIVE.subList(0, 3),
                List.of(ARCHIVE.get(0), ARCHIVE.get(1), ARCHIVE.get(2), p(1148, 1026), p(1142, 1026)),
                List.of(ARCHIVE.get(0), ARCHIVE.get(1), ARCHIVE.get(2), p(1142, 1032).above(), p(1136, 1032)),
                List.of(ARCHIVE.get(0), ARCHIVE.get(1), ARCHIVE.get(2), p(1155, 1032), p(1142, 1032)))) {
            int published = route == ARCHIVE ? 2 : route.size() - 1;
            var f = frame(route, 1, OVERSHOOT, 200, published);
            need(near(f.end(), 12) && new WaveFlow.State().plan(f, 1, 1, OVERSHOOT, List.of(), BODY, ground::flow, true)
                    .wanted() == null, "no return through unpublished segment, terminal, elbow, rise or reversal");
            need(!f.passed(OVERSHOOT, BODY), "no credit beyond proven straight span");
        }
        var corner = List.of(p(0, 0), p(6, 0), p(6, 6), p(12, 6));
        var pivot = frame(corner, 1, new Vec3(6.5, Y, 3), 200, 3);
        need(pivot.turn() && !pivot.wideSurface() && !pivot.passed(new Vec3(6.5, Y, 3), BODY)
                && pivot.passed(new Vec3(6.5, Y, .5), BODY), "corner still requires full pivot footprint");
        var ledge = List.of(p(12, 0).above(), p(6, 0), p(0, 0));
        need(!frame(ledge, 1, new Vec3(6, Y, .5), 200, 2).wideSurface(), "existing landing handoff is not widened");
    }

    private static void obstructions() {
        var ground = new Ground();
        var wide = frame(ARCHIVE, 1, OVERSHOOT, 200, 3);
        ground.obstacle = new AABB(1147.45, Y, 1026, 1147.55, Y + 2, 1040);
        var denied = new WaveFlow.State().plan(wide, 1, 1, OVERSHOOT, List.of(), BODY, ground::flow, true);
        need(denied.wanted() == null && denied.required().check() == Check.BLOCKED, "mandatory wall also blocks short fallback");
        ground.obstacle = null;
        ground.unknown = p(1146, 1032);
        denied = new WaveFlow.State().plan(wide, 1, 1, OVERSHOOT, List.of(), BODY, ground::flow, true);
        need(denied.wanted() == null && denied.required().check() == Check.UNKNOWN, "mandatory UNKNOWN is not a fallback permit");
        ground.unknown = null;

        var pose = new Vec3(2.5, Y, 4.5);
        var f = frame(List.of(p(0, 0), p(6, 0), p(12, 0)), 1, pose, 200, 2);
        var open = new WaveFlow.State().plan(f, 1, 1, pose, List.of(), BODY, ground::flow, true);
        need(open.wanted() != null && near(f.side(open.wanted()), 4), "open lane uses extra width");
        ground.obstacle = new AABB(4.8, Y, 4.7, 5.8, Y + 2, 4.9); // misses the centreline of this lane, hits its body
        var narrow = new WaveFlow.State().plan(f, 1, 1, pose, List.of(), BODY, ground::flow, true);
        need(narrow.required().check() == Check.OK && narrow.shoulder() == Check.BLOCKED && narrow.wanted() != null
                && f.along(narrow.wanted()) > f.along(pose) && Math.abs(f.side(narrow.wanted())) < 2
                && ground.flow(pose, narrow.wanted()).check() == Check.OK, "swept footprint compresses optional shoulder");
    }

    private static void evidence() {
        var group = new WaveRun.Group(1, 0, new March("test", UUID.randomUUID()));
        group.trail = ARCHIVE.stream().map(FlatTerrain::cell).toList();
        group.lengthAt = new double[]{0, 6, 12, 18, 24};
        group.frontier = 2;
        group.revision = 1;
        var a = new WaveRun.Actor(null, UUID.randomUUID(), group, 0);
        a.cursor = 1;
        var ground = new Ground();
        var f = frame(ARCHIVE, a.cursor, OVERSHOOT, 200, WaveRun.nextPublished(group));
        var plan = a.flow.plan(f, group.revision, a.slot, OVERSHOOT, List.of(), BODY, ground::flow, true);
        a.flow.commanded = plan.frame();
        var to = plan.wanted();
        var post = OVERSHOOT.add(-.18, 0, 0);
        a.lastPosition = post;
        a.postTick = 50;
        a.flow.observe(50, false, true, OVERSHOOT, post, to, BODY);
        need(!WaveRun.confirmFlowGate(a, post, 51, ground::flow), "only a consumed MOVE can contribute evidence");
        a.flow.observe(50, true, false, OVERSHOOT, post, to, BODY);
        need(!WaveRun.confirmFlowGate(a, post, 51, ground::flow), "unpowered POST earns nothing");
        a.flow.observe(50, true, true, OVERSHOOT.add(2, 0, 0), post, to, BODY);
        need(!WaveRun.confirmFlowGate(a, post, 51, ground::flow), "teleport-sized delta earns nothing");
        a.flow.observe(50, true, true, post, post, to, BODY);
        need(!WaveRun.confirmFlowGate(a, post, 51, ground::flow), "a stationary consumed MOVE earns nothing");
        var high = post.add(0, .1, 0);
        a.lastPosition = high;
        a.flow.observe(50, true, true, OVERSHOOT, high, to, BODY);
        need(!WaveRun.confirmFlowGate(a, high, 51, ground::flow), "planar projection at the wrong height earns nothing");
        a.lastPosition = post;
        a.flow.observe(50, true, true, OVERSHOOT, post, to, BODY);
        need(!WaveRun.confirmFlowGate(a, post, 52, ground::flow), "stale POST earns nothing");
        group.revision++;
        need(!WaveRun.confirmFlowGate(a, post, 51, ground::flow), "old MOVE revision earns nothing");
        group.revision--;
        ground.obstacle = new AABB(1148, Y, 1034, 1148.4, Y + 2, 1034.2);
        need(!WaveRun.confirmFlowGate(a, post, 51, ground::flow) && a.cursor == 1, "fresh transverse wall prevents confirmation");
        ground.obstacle = null;
        ground.unknown = p(1148, 1034);
        need(!WaveRun.confirmFlowGate(a, post, 51, ground::flow) && a.cursor == 1, "fresh transverse UNKNOWN prevents confirmation");
        ground.unknown = null;
        need(WaveRun.confirmFlowGate(a, post, 51, ground::flow) && a.cursor == 2 && group.frontier == 2
                && !WaveRun.confirmFlowGate(a, post, 51, ground::flow), "valid POST credits one old gate, never the lookahead");
    }

    public static void main(String[] args) {
        width();
        rejoin();
        limits();
        obstructions();
        evidence();
        System.out.println("WaveWidthOffline PASS");
    }
}
