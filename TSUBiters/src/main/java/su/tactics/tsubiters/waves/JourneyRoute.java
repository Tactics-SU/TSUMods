package su.tactics.tsubiters.waves;

import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.HordeMarchChunks.Chunk;
import su.tactics.tsubiters.route.FlatGroupRoute.Cell;
import static su.tactics.tsubiters.waves.GroupDecisionTrace.*;
import static su.tactics.tsubiters.waves.WaveMetrics.Kind;
import static su.tactics.tsubiters.waves.LocalPathTrace.causes;

/** One server-thread owner per surface group. A growing prefix is distinct from a destructive replan. */
final class JourneyRoute {
    private List<BlockPos> points = List.of();
    private long nextTry;
    private final java.util.LinkedHashMap<Integer,SwarmCorridor> corridors = new java.util.LinkedHashMap<>();
    private final ServerLevel level;
    private final FlatTerrain terrain;
    private final BlockPos goal;

    JourneyRoute(ServerLevel level, FlatTerrain terrain, BlockPos goal) {
        this.level = level;
        this.terrain = terrain;
        this.goal = goal;
    }

    BlockPos point(int i) { return points.get(i); }

    SwarmCorridor corridor(WaveRun.Group group, int cursor) {
        var section = corridors.computeIfAbsent(cursor,
                i -> new SwarmCorridor(points,group.revision,i,finalSection()));
        if (corridors.size()>16) corridors.pollFirstEntry();
        return section;
    }
    boolean finalSection() { return !points.isEmpty() && goal.equals(points.getLast()); }

    static WaveRules.Box localBounds(BlockPos start, BlockPos end) {
        int pad = WaveRules.MAP_PAD;
        return new WaveRules.Box(Math.min(start.getX(), end.getX()) - pad, Math.min(start.getZ(), end.getZ()) - pad,
                Math.abs(start.getX() - end.getX()) + 2 * pad + 1, Math.abs(start.getZ() - end.getZ()) + 2 * pad + 1);
    }

    SwarmField field(SwarmCorridor section,double half,double height) {
        return new SwarmField(section,new SurfaceWorld(level,terrain.bounds,null,false,null),half,height,2048);
    }

    private WaveJourney.Survey survey() {
        // A fresh guarded view validates cached survey inputs. No chunk enters the prefix.
        var world = new SurfaceWorld(level, terrain.bounds, null, false, null);
        return new WaveJourney.Survey() {
            public BlockPos at(Cell c) {
                var col = world.column(c.x(), c.z());
                return col.check() == FlatTerrain.Check.OK && col.clear() >= 2 ? new BlockPos(c.x(), col.y(), c.z()) : null;
            }
            public WaveJourney.Segment route(BlockPos from, BlockPos to, int budget) {
                var result = SurfaceRoute.search(world, localBounds(from, to), from, to, 0, budget, WaveRules.MAX_LEG);
                return new WaveJourney.Segment(result.status().name(), result.visited(), result.points());
            }
        };
    }

    RouteWork install(WaveMetrics metrics, WaveRun.Group group, BlockPos start, long tick, long request, boolean rebuild,
                      WaveRun.ForwardJoin join) {
        int anchor = rebuild ? group.frontier : points.size() - 1;
        List<BlockPos> prefix = points.subList(0, anchor + 1);
        long begin = System.nanoTime();
        var segment = WaveJourney.plan(survey(), start, goal, terrain.bounds);
        long elapsed = System.nanoTime() - begin;
        group.routeNs += elapsed;
        group.routeVisits += segment.visited();
        long commit = System.nanoTime();
        List<BlockPos> next = !segment.found() ? List.of() : rebuild || prefix.isEmpty()
                ? WaveJourney.append(prefix, segment.points())
                : WaveJourney.extend(prefix, segment.points(), WaveRun.nextPublished(group));
        int retained = prefix.size();
        if (!next.isEmpty() && !rebuild) {
            retained = 0;
            while (retained < Math.min(prefix.size(),next.size()) && prefix.get(retained).equals(next.get(retained))) retained++;
        }
        if (rebuild && !next.isEmpty()) {
            // Same forward-only graft gate as flat routes. Never rewrite a traversed elevation.
            var suffix = segment.points().stream().map(FlatTerrain::cell).toList();
            if (WaveRun.forwardTrail(group, suffix, join).isEmpty()) next = List.of();
        }
        String status = next.isEmpty() && segment.found() ? "FOUND_NOT_COMMITTED" : segment.status();
        group.routeStatus = status;
        if (!next.isEmpty()) {
            points = next;
            corridors.clear();
            group.trail = points.stream().map(FlatTerrain::cell).toList();
            group.lengthAt = new double[points.size()];
            for (int i = 1; i < points.size(); i++) group.lengthAt[i] = group.lengthAt[i-1]
                    + WaveRules.distance(group.trail.get(i-1), group.trail.get(i));
            group.length = group.lengthAt[points.size()-1];
            group.revision++;
            if (metrics.recordingEvents()) {
                var xyz = points.stream().map(LocalSweep::xyz).toList();
                group.routeEvent = metrics.event(tick, group.scope(), Kind.ROUTE_SNAPSHOT, causes(request), Map.of(
                        "revision", group.revision, "segments", xyz.size()-1, "waypoints", xyz, "length_blocks", group.length,
                        "source", xyz.getFirst(), "goal", xyz.getLast(), "final_section", finalSection()));
            } else {
                metrics.countAtLimit(Kind.ROUTE_SNAPSHOT);
                group.routeEvent = 0;
            }
        }
        return new RouteWork(status, segment.visited(), 0, elapsed, System.nanoTime() - commit, 0,
                Map.of("strategy", "SURFACE_ASTAR", "prefix_points", retained, "final_section", finalSection()));
    }

    void extend(WaveMetrics metrics, WaveRun.Group group, long tick) {
        if (finalSection() || tick < nextTry || group.rebuild != null || points.isEmpty()
                || group.length - group.lengthAt[group.frontier] > WaveJourney.LEAD) return;
        nextTry = tick + WaveJourney.RETRY;
        var reason = "SURFACE_EXTEND";
        var trigger = GroupDecisionTrace.trigger(metrics, group, null, tick, reason, 0);
        var pending = GroupDecisionTrace.request(metrics, group, null, tick, reason, trigger);
        var before = metrics.recordingEvents() ? GroupDecisionTrace.snapshot(metrics, group, tick) : null;
        RouteWork work;
        try {
            work = install(metrics, group, points.getLast(), tick, pending == null ? 0 : pending.id, false, null);
        } catch (RuntimeException error) {
            GroupDecisionTrace.decision(metrics, group, pending, tick, Status.CANCELED, "EXTEND_EXCEPTION", before,
                    null, 0, 0, "KEEP_PREFIX", Map.of());
            throw error;
        }
        if (work.found()) for (var member : group.members) {
            var order = member.order;
            if (order != null) {
                // All issued goals are at or before nextPublished, retained even on a loop splice.
                order.revision = group.revision;
                order.routeId = group.routeEvent;
                order.routePoints = group.trail.size();
            }
        }
        GroupDecisionTrace.decision(metrics, group, pending, tick, Status.EXECUTED, work.result(), before, work, 0,
                work.found() ? group.routeEvent : 0, work.found() ? "EXTENDED_PREFIX" : "KEEP_PREFIX", Map.of());
    }

    WaveFlow.Frame frame(WaveRun.Group group, int cursor, Vec3 pose) {
        return surfaceFrame(group.trail, points, cursor, pose, group.members.size(), WaveRun.nextPublished(group));
    }

    static WaveFlow.Frame surfaceFrame(List<Cell> trail, List<BlockPos> points, int cursor, Vec3 pose) {
        int height = points.get(cursor).getY();
        var frame = WaveFlow.frame(trail, cursor, height);
        if (frame == null) return null;
        boolean step = points.get(cursor - 1).getY() != height;
        boolean stepAhead = cursor + 1 < points.size() && points.get(cursor + 1).getY() != height;
        // Gravity and peers may carry a body past the landing. Once grounded at the right height,
        // let it aim along the next collinear span instead of pulling it back onto the step.
        // This grants no cursor credit: MOVE, a fresh POST and a live cross-section are still required.
        boolean landedBeyond = Math.abs(pose.y - height) <= LocalSweep.CONTACT_EPS && frame.along(pose) >= frame.gate();
        if (stepAhead || step && !landedBeyond)
            return new WaveFlow.Frame(cursor, frame.start(), frame.dx(), frame.dz(), frame.gate(), frame.gate(), false);
        return frame;
    }

    static WaveFlow.Frame surfaceFrame(List<Cell> trail, List<BlockPos> points, int cursor, Vec3 pose,
                                      int initialSize, int published) {
        var frame = surfaceFrame(trail, points, cursor, pose);
        if (initialSize <= 10 || frame == null || frame.end() <= frame.gate()) return frame;
        int height = points.get(cursor).getY();
        if (points.get(cursor - 1).getY() != height || Math.abs(pose.y - height) > LocalSweep.CONTACT_EPS)
            return frame;
        double end = frame.end();
        int last = cursor + 1; // already checked for heading and height by the ordinary frame
        double along = frame.along(pose);
        // If the ordinary lookahead is behind us, extend only to the first forward waypoint
        // on this same straight, level, published section. The gate to confirm doesn't change.
        for (int i = last + 1; end <= along + LocalSweep.CONTACT_EPS && i <= Math.min(published, points.size() - 1); ++i) {
            var from = points.get(i - 1);
            var to = points.get(i);
            int x = to.getX() - from.getX(), z = to.getZ() - from.getZ();
            if (to.getY() != height || Integer.signum(x) != frame.dx() || Integer.signum(z) != frame.dz()) break;
            end += Math.abs(x) + Math.abs(z);
            last = i;
        }
        return new WaveFlow.Frame(cursor, frame.start(), frame.dx(), frame.dz(), frame.gate(), end,
                last == points.size() - 1, WaveFlow.surfaceHalfWidth(initialSize));
    }

    WaveFlow.Result flowCheck(WaveRun.Actor actor, Set<Chunk> allowed, Vec3... path) {
        var mob = actor.mob;
        var world = new SurfaceWorld(level, terrain.bounds, allowed, true, mob, true);
        for (int i = 1; i < path.length; i++) {
            var result = SurfaceSweep.march(world, mob.getBbWidth() / 2.0, mob.getBbHeight(), path[i-1], path[i]);
            if (result != FlatTerrain.Check.OK) return new WaveFlow.Result(result, null);
        }
        return new WaveFlow.Result(FlatTerrain.Check.OK, null);
    }
}
