package su.tactics.tsubiters.waves;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.route.FlatGroupRoute.Cell;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;

/** Local flat steering, not a planner or chunk requester. Checkpoints label the trail, not formation slots. */
final class WaveFlow {
    static final double LOOK = 2.8, MAX_LANE = 2.4;
    private static final double PASS_MARGIN = .30, LEGACY_HALF_WIDTH = MAX_LANE + PASS_MARGIN;
    private static final double MIN_MOTION = .025, EPS = 1e-6;

    static double surfaceHalfWidth(int initialSize) {
        return initialSize <= 10 ? LEGACY_HALF_WIDTH
                : Math.min(6, LEGACY_HALF_WIDTH + .26 * (Math.sqrt(initialSize) - Math.sqrt(10)));
    }

    /** The route source is an orientation reference, never a muster point. */
    static int firstCursor(List<Cell> trail) { return Math.min(1, trail.size() - 1); }

    record Frame(int cursor, Vec3 start, int dx, int dz, double gate, double end, boolean terminal, double halfWidth) {
        Frame(int cursor, Vec3 start, int dx, int dz, double gate, double end, boolean terminal) {
            this(cursor, start, dx, dz, gate, end, terminal, LEGACY_HALF_WIDTH);
        }
        boolean wideSurface() { return halfWidth > LEGACY_HALF_WIDTH; }
        double laneLimit() { return wideSurface() ? halfWidth - PASS_MARGIN : MAX_LANE; }
        double along(Vec3 v) { return (v.x - start.x) * dx + (v.z - start.z) * dz; }
        double side(Vec3 v) { return (v.z - start.z) * dx - (v.x - start.x) * dz; }
        Vec3 at(double along, double side) { return start.add(dx * along - dz * side, 0, dz * along + dx * side); }
        boolean turn() { return !terminal && end == gate; }
        double speedFactor(Vec3 pos) {
            // Brake for the pivot; native velocity is deliberately not overwritten.
            return turn() ? Math.clamp(.50 + .50 * (gate - along(pos)), .50, 1) : 1;
        }
        boolean passed(Vec3 v, double bodyWidth) {
            // Turn only when the entire footprint fits the pivot cell (SMALL), not as soon as
            // the head reaches the corner. A 0.42 radius cuts the outside of a one-cell elbow.
            double pivot = Math.max(.035, .5 - bodyWidth / 2 - .025);
            return turn() ? Math.hypot(along(v) - gate, side(v)) <= pivot
                    : along(v) >= gate - .06 && Math.abs(side(v)) <= halfWidth
                        && (!wideSurface() || along(v) <= end + EPS && Math.abs(v.y - start.y) <= EPS);
        }
        Vec3 crossSection(Vec3 pose) {
            double x = along(pose);
            // A widened frame certifies one straight, level span. Check the actual section when
            // past an old gate, not a long diagonal backwards across several swept columns.
            return at(wideSurface() && x >= gate && x <= end ? x : Math.clamp(x, gate - .45, gate + .45), 0);
        }
    }

    /** Extend at most one collinear section. A bend is never extrapolated through. */
    static Frame frame(List<Cell> trail, int cursor, double y) {
        if (cursor < 1 || cursor >= trail.size()) return null;
        var a = trail.get(cursor - 1);
        var b = trail.get(cursor);
        int x = b.x() - a.x(), z = b.z() - a.z();
        if ((x == 0) == (z == 0)) return null;
        int dx = Integer.signum(x), dz = Integer.signum(z);
        double gate = Math.abs(x) + Math.abs(z), end = gate;
        int last = cursor;
        if (cursor + 1 < trail.size()) {
            var c = trail.get(cursor + 1);
            if (Integer.signum(c.x() - b.x()) == dx && Integer.signum(c.z() - b.z()) == dz) {
                end += Math.abs(c.x() - b.x()) + Math.abs(c.z() - b.z());
                last++;
            }
        }
        return new Frame(cursor, new Vec3(a.x() + .5, y, a.z() + .5), dx, dz, gate, end, last == trail.size() - 1);
    }

    record Peer(int slot, Vec3 pos) {}
    record Result(Check check, BlockPos obstruction) {}
    interface Sweep { Result path(Vec3... points); }
    record Plan(Frame frame, Vec3 wanted, Result required, Check shoulder) {}

    /** Keep lateral order; only nearby peers contribute, never pull toward a centroid. */
    static double spread(Frame f, int slot, Vec3 pos, List<Peer> peers, double bodyWidth) {
        double repulsion = 0;
        double separation = Math.max(.85, bodyWidth + .30);
        for (var peer : peers) {
            if (peer.slot() == slot) continue;
            double lead = Math.abs(f.along(peer.pos()) - f.along(pos));
            double side = f.side(pos) - f.side(peer.pos());
            if (lead >= 1.45 || Math.abs(side) >= separation) continue;
            double sign = Math.abs(side) < .04 ? Integer.signum(slot - peer.slot()) : Math.signum(side);
            repulsion += sign * (1 - lead / 1.45) * (separation - Math.abs(side));
        }
        return Math.clamp(repulsion, -.65, .65);
    }

    static final class State {
        private boolean seated;
        private double preferred, steering, width = 1;
        private int dx, dz, revision;
        Frame commanded;
        long sampled = Long.MIN_VALUE;
        int stalled, forwardRun;
        boolean crossed, powerHold;
        long permits, driven, shoulderDenials, gates;
        double forwardBlocks;

        boolean current(int routeRevision, long tick) { return revision == routeRevision && sampled == tick; }

        Plan plan(Frame frame, int revision, int slot, Vec3 pos, List<Peer> peers, double bodyWidth, Sweep sweep) {
            return plan(frame, revision, slot, pos, peers, bodyWidth, sweep, false);
        }

        Plan plan(Frame frame, int revision, int slot, Vec3 pos, List<Peer> peers, double bodyWidth, Sweep sweep,
                  boolean surface) {
            double limit = frame.laneLimit();
            if (!seated) {
                // The first pose is the accepted spawn seat (or the first usable witnessed pose).
                preferred = Math.clamp(frame.side(pos), -limit, limit);
                seated = true;
            }
            if (dx != frame.dx() || dz != frame.dz() || this.revision != revision) {
                // Signed lane preference is relative to the marching direction, not world X/Z.
                steering = Math.clamp(frame.side(pos), -limit, limit);
                dx = frame.dx(); dz = frame.dz(); this.revision = revision;
            }
            double along = frame.along(pos), side = frame.side(pos);
            double aim = Math.min(frame.end(), Math.max(.55, along + LOOK));
            if (frame.wideSurface() && aim <= along + EPS)
                return new Plan(frame, null, new Result(Check.OK, null), null);
            var base = frame.at(aim, 0);
            var guard = frame.at(Math.min(frame.end(), aim + 1.0), 0);
            var mandatory = sweep.path(pos, base, guard);
            if (surface && frame.turn() && aim == frame.gate() && Math.abs(pos.y-base.y-1) <= EPS
                    && (mandatory.check() == Check.OK || mandatory.check() == Check.HEIGHT || mandatory.check() == Check.BLOCKED)) {
                // A SMALL centred exactly on the lower tile still grazes the upper riser
                // under tiny lateral drift. Aim into the landing, away from a high flank.
                // Both the swept approach and the ground link back to the real gate must fit.
                double inset = Math.copySign(.22, side);
                for (int i=0; i<3; i++) {
                    var landing = frame.at(aim+.22, i==0 ? inset : i==1 ? -inset : 0);
                    var link = sweep.path(pos,landing,base);
                    if (link.check()==Check.OK) return new Plan(frame,landing,link,null);
                }
            }
            if (mandatory.check() != Check.OK) {
                // A distant obstruction can require centering. Prefer a bend which still
                // moves along the route, rather than oscillating across the same section.
                if (surface && (mandatory.check() == Check.HEIGHT || mandatory.check() == Check.BLOCKED)
                        && aim - along > .70 && Math.abs(side) <= frame.halfWidth()) {
                    var at = frame.at(Math.min(aim-.35, along+1),0);
                    var bend = new Vec3(at.x,pos.y,at.z);
                    var via = sweep.path(pos,bend,base,guard);
                    if (via.check() == Check.OK) {
                        steering = 0;
                        return new Plan(frame,bend,via,null);
                    }
                }
                // A previous gate may have been earned off-centre. Before asking the native
                // finder, try a perpendicular return to the spine (no gate credit for planning).
                if (surface && (mandatory.check() == Check.HEIGHT || mandatory.check() == Check.BLOCKED)
                        && Math.abs(side) > EPS && Math.abs(side) <= frame.halfWidth() && aim > along + EPS) {
                    var centre = frame.at(along, 0);
                    // A step can begin on the old level. Do not invent a vertical MOVE.
                    var pivot = new Vec3(centre.x, pos.y, centre.z);
                    var via = sweep.path(pos, pivot, base, guard);
                    if (via.check() == Check.OK) {
                        steering = 0;
                        // Cross the centre slightly when clear; otherwise steering can stop
                        // a few hundredths short of clearing the corner with a one-block body.
                        var past = pivot.add(frame.dz() * Math.copySign(.14, side), 0,
                                -frame.dx() * Math.copySign(.14, side));
                        if (sweep.path(pos, past, base, guard).check() == Check.OK) pivot = past;
                        return new Plan(frame, pivot, via, null);
                    }
                }
                // A long diagonal from a wide lane can hit the mouth before it has compressed.
                // Allow a shorter verified centre approach, not forward travel through the obstruction.
                if (mandatory.check() == Check.BLOCKED && aim - along > 1.40) {
                    var near = frame.at(along + .90, 0);
                    var shortCheck = sweep.path(pos, near, frame.at(along + 1.40, 0));
                    if (shortCheck.check() == Check.OK) {
                        steering = 0;
                        width = Math.max(.16, width - .24);
                        return new Plan(frame, near, shortCheck, null);
                    }
                }
                return new Plan(frame, null, mandatory, null);
            }
            // No steering backwards on a straight. At a corner the verified centre is the pivot.
            if (!frame.turn() && !frame.terminal() && aim <= along + EPS)
                return new Plan(frame, null, mandatory, null);
            double taper = Math.clamp((frame.end() - aim) / 1.4, 0, 1);
            double makeRoom = spread(frame, slot, pos, peers, bodyWidth);
            // Keep the seat's lane on average, with damped corrections rather than oscillating neighbours.
            double desire = Math.clamp(preferred + makeRoom, -limit, limit) * width * taper;
            double lane = Math.clamp(desire, steering - .10, steering + .10);
            lane = Math.clamp(lane, side - .55 * Math.max(0, aim - along), side + .55 * Math.max(0, aim - along));
            lane = Math.clamp(lane, -limit * taper, limit * taper);
            if (Math.abs(lane) < .04) {
                steering = 0;
                width = Math.min(1, width + .05);
                return new Plan(frame, base, mandatory, null);
            }
            // On a natural bank the exact lane can be clear while the next lateral push would
            // strand the body over fluid. Probe one extra body width ahead on the OUTSIDE only.
            // This preview may narrow a lane; it never certifies MOVE or reports a blockade.
            if (surface && Math.abs(lane) > .40) {
                double outside = Math.copySign(limit + bodyWidth, lane);
                var edge = frame.at(aim, outside);
                var ahead = frame.at(Math.min(frame.end(), aim + LOOK), outside);
                if (sweep.path(edge, ahead).check() != Check.OK)
                    lane = Math.clamp(lane, -limit * .40, limit * .40);
            }
            var optional = frame.at(aim, lane);
            var shoulder = sweep.path(pos, optional, guard).check();
            if (shoulder == Check.OK) {
                steering = lane;
                width = Math.min(1, width + .05);
                return new Plan(frame, optional, mandatory, shoulder);
            }
            shoulderDenials++;
            width = Math.max(.16, width - .24);
            // A narrower, wholly checked move can keep momentum rather than snapping to centre.
            if (Math.abs(lane) >= .30) {
                var narrow = frame.at(aim, lane * .40);
                if (sweep.path(pos, narrow, guard).check() == Check.OK) {
                    steering = lane * .40;
                    return new Plan(frame, narrow, mandatory, shoulder);
                }
            }
            steering = 0;
            return new Plan(frame, base, mandatory, shoulder);
        }

        void observe(long tick, boolean consumed, boolean powered, Vec3 before, Vec3 now, Vec3 wanted, double bodyWidth) {
            crossed = false;
            if (!consumed || before == null || wanted == null || commanded == null) {
                sampled = Long.MIN_VALUE; stalled = forwardRun = 0; return;
            }
            if (sampled != tick - 1) stalled = forwardRun = 0;
            sampled = tick;
            driven++;
            double delta = commanded.along(now) - commanded.along(before);
            double approach = before.distanceTo(wanted) - now.distanceTo(wanted);
            boolean local = !commanded.wideSurface() || before.distanceToSqr(now) <= 4
                    && Math.abs(before.y - commanded.start().y) <= EPS;
            boolean forward = powered && local && delta >= MIN_MOTION && approach >= MIN_MOTION;
            // Steering toward a temporary alignment point is not progress around the
            // corner unless the actual gate also gets closer.
            var gate = commanded.at(commanded.gate(),0);
            boolean pivot = powered && commanded.turn() && approach >= MIN_MOTION
                    && before.distanceTo(gate) - now.distanceTo(gate) >= MIN_MOTION;
            stalled = forward || pivot ? 0 : stalled + 1;
            forwardRun = forward ? forwardRun + 1 : 0;
            if (forward) forwardBlocks += delta;
            crossed = (forward || pivot) && commanded.passed(now, bodyWidth);
        }
    }
}
