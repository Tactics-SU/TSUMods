package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.world.phys.Vec3;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;

/** Local fan-out from each witnessed position. A seat is not a route waypoint or a combat target. */
final class WaveDeploy {
    private static final double EPS = LocalSweep.CONTACT_EPS;
    private static final double ARRIVAL = 1.35, MIN_MOVE = 4, MAX_MOVE = 14.5;
    // Leave room for the footprint inside the original survey. These are not ticket requests.
    private static final int END = WaveRules.SURFACE_PAD - 3, SIDE = WaveRules.SURFACE_PAD - 4;
    private static final int VALID_PER_CALL = 4, OFFSETS_PER_CALL = 512;
    private static final double SPAN = 1.4;
    private static final int MAX_SPANS = 32;

    private record Offset(int along, int side) {}
    private record Seat(int along, int side, int y) {}
    private static final List<Offset> OFFSETS = offsets();
    private static final class Probe {
        Seat base, held;
        Vec3 focus;
        int next, opposite, direction, wing;
    }

    private final Vec3 center;
    private final double x0, z0;
    private final int dx, dz;
    private final double scale;
    private final Map<Integer, Probe> probes = new HashMap<>();
    private final Set<Seat> reserved = new HashSet<>();

    WaveDeploy(Vec3 center, int dx, int dz, int size) {
        if (!finite(center) || Math.abs(dx) + Math.abs(dz) != 1 || size < 1)
            throw new IllegalArgumentException("deployment needs a finite center, axial heading and positive group size");
        this.center = center;
        this.dx = dx;
        this.dz = dz;
        x0 = Math.floor(center.x) + .5;
        z0 = Math.floor(center.z) + .5;
        scale = Math.min(1, Math.sqrt(size / 200.0));
    }

    Vec3 assign(int slot, Vec3 pos, Vec3 focus, Predicate<Vec3> valid) {
        return assignChecked(slot, pos, focus, p -> valid.test(p) ? Check.OK : Check.PATH_CHANGED);
    }

    Vec3 assignChecked(int slot, Vec3 pos, Vec3 focus, Function<Vec3, Check> valid) {
        if (!finite(pos) || !finite(focus) || Math.abs(pos.y - Math.rint(pos.y)) > EPS) return null;
        double along = (pos.x - x0) * dx + (pos.z - z0) * dz;
        double side = (pos.z - z0) * dx - (pos.x - x0) * dz;
        double fAlong = (focus.x - pos.x) * dx + (focus.z - pos.z) * dz;
        double fSide = (focus.z - pos.z) * dx - (focus.x - pos.x) * dz;
        double focusLength = Math.max(1, Math.hypot(fAlong, fSide));
        boolean nearEnd = along <= END + 6;
        boolean nearSides = Math.abs(side) <= SIDE + 6;
        boolean atOrder = horizontalSqr(focus, center) <= EPS * EPS;
        // Do not turn the head back to the order point. A distinct distant source behind us
        // can turn the fan; a body already outside the end cap can recover inward.
        boolean returnFromCap = nearEnd && along > END + EPS;
        boolean sourceBehind = fAlong < -8 && (!atOrder || !nearEnd) && -fAlong >= Math.abs(fSide);
        int direction = returnFromCap || sourceBehind ? -1 : 1;
        int wing = Math.abs(side) < .75 ? ((slot & 1) == 0 ? 1 : -1) : side < 0 ? -1 : 1;
        // Two independent phases avoid concentric rows for a dense front. Measure progress
        // and lateral spread from this body, not from the end of the route.
        double depth = 4 + (3 + 5 * scale) * phase(slot, .6180339887498949);
        double spread = 3 + (3 + 3 * scale) * phase(slot, .7548776662466927);
        double wantedAlong = along + direction * depth * (1 - .30 * Math.abs(fSide) / focusLength);
        double wantedSide = side + wing * spread + 5 * fSide / focusLength;
        if (nearEnd) wantedAlong = Math.min(END, wantedAlong);
        if (nearSides) wantedSide = wing * Math.clamp(wing * wantedSide, 1, SIDE);
        var base = new Seat((int) Math.round(wantedAlong), (int) Math.round(wantedSide), (int) Math.rint(pos.y));
        var probe = probes.computeIfAbsent(slot, ignored -> new Probe());
        if (!base.equals(probe.base) || horizontalSqr(focus, probe.focus) > EPS * EPS
                || direction != probe.direction || wing != probe.wing) {
            probe.base = base;
            probe.focus = focus;
            probe.direction = direction;
            probe.wing = wing;
            probe.next = probe.opposite = 0;
        }
        int oppositeBase = (int) Math.round(-wing * Math.clamp(-wing * (side - wing * spread + 5 * fSide / focusLength), 1, SIDE));
        // A geometric refusal buys one immediate probe across the axis, not another budget.
        // Missing data and rejected/reserved seats do not reverse an otherwise normal fan.
        boolean other = false, triedOther = false;
        for (int checked = 0, scanned = 0; checked < VALID_PER_CALL && scanned < OFFSETS_PER_CALL;) {
            if (other && probe.opposite == OFFSETS.size()) other = false;
            if (!other && probe.next == OFFSETS.size()) break;
            var offset = OFFSETS.get(other ? probe.opposite++ : probe.next++);
            scanned++;
            int a = base.along + offset.along, s = (other ? oppositeBase : base.side) + offset.side;
            if (nearEnd && a > END || direction * (a - along) < -EPS) continue;
            if (nearEnd && direction > 0 && along >= -2.5 && along <= 2.5 && a < 3) continue;
            if (nearSides && (Math.abs(s) > SIDE || (other ? -wing : wing) * s < 1)) continue;
            if (!nearSides && Math.abs(s - side) > SIDE) continue;
            double da = a - along, ds = s - side, distanceSqr = da * da + ds * ds;
            if (distanceSqr < MIN_MOVE * MIN_MOVE || distanceSqr > MAX_MOVE * MAX_MOVE) continue;
            var seat = new Seat(a, s, base.y);
            if (reserved.contains(seat)) continue; // includes this slot's old seat on replacement
            var goal = new Vec3(x0 + dx * a - dz * s, pos.y, z0 + dz * a + dx * s);
            checked++;
            Check result = valid.apply(goal);
            if (other) { other = false; triedOther = true; }
            else if (!triedOther && nearSides && (result == Check.HEIGHT || result == Check.BLOCKED)) other = true;
            if (result != Check.OK) continue;
            if (probe.held != null) reserved.remove(probe.held);
            reserved.add(seat);
            probe.held = seat;
            if (probe.opposite == OFFSETS.size()) probe.opposite = 0;
            return goal;
        }
        if (probe.next == OFFSETS.size()) probe.next = 0;
        if (probe.opposite == OFFSETS.size()) probe.opposite = 0;
        return null;
    }

    void release(int slot) {
        var probe = probes.remove(slot);
        if (probe != null && probe.held != null) reserved.remove(probe.held);
    }

    boolean at(Vec3 pos, Vec3 goal) {
        return sameHeight(pos, goal) && horizontalSqr(pos, goal) <= ARRIVAL * ARRIVAL;
    }

    Vec3 aim(Vec3 pos, Vec3 goal) {
        double distance = pos.distanceTo(goal);
        return distance <= WaveFlow.LOOK ? goal : pos.lerp(goal, WaveFlow.LOOK / distance);
    }

    static boolean clear(Vec3 from, Vec3 to, WaveFlow.Sweep sweep) {
        return check(from, to, sweep) == Check.OK;
    }

    static Check check(Vec3 from, Vec3 to, WaveFlow.Sweep sweep) {
        if (!sameHeight(from, to)) return Check.HEIGHT;
        double distance = Math.sqrt(horizontalSqr(from, to));
        if (distance > MAX_SPANS * SPAN) return Check.BUDGET;
        int spans = Math.max(1, (int) Math.ceil(distance / SPAN));
        // Even for SurfaceSweep's maximum half-width of 2 one projected length is < 1,
        // the other <= 1.4: (ceil(4+1)+1) * (ceil(4+1.4)+1) <= 42 columns.
        // One call lets the live surface adapter reuse its read-only column view across spans.
        if (spans == 1) return sweep.path(from, to).check();
        var points = new Vec3[spans + 1];
        points[0] = from;
        for (int i = 1; i < spans; i++) points[i] = from.lerp(to, (double) i / spans);
        points[spans] = to;
        return sweep.path(points).check();
    }

    private static boolean sameHeight(Vec3 a, Vec3 b) {
        return finite(a) && finite(b) && Math.abs(a.y - b.y) <= EPS;
    }

    private static boolean finite(Vec3 v) {
        return v != null && Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }

    private static double horizontalSqr(Vec3 a, Vec3 b) {
        double x = a.x - b.x, z = a.z - b.z;
        return x * x + z * z;
    }

    private static double phase(int slot, double step) {
        double value = (slot + .5) * step;
        return value - Math.floor(value);
    }

    private static List<Offset> offsets() {
        // Every possible candidate within MAX_MOVE of the body is at most about 2 * MAX_MOVE
        // from the preferred seat. Enumerate once; each bounded probe can resume by index.
        int limit = (int) Math.ceil(2 * MAX_MOVE + 1);
        var points = new ArrayList<Offset>();
        for (int a = -limit; a <= limit; a++) for (int s = -limit; s <= limit; s++) points.add(new Offset(a, s));
        points.sort(Comparator.comparingInt(p -> p.along * p.along + p.side * p.side));
        return List.copyOf(points);
    }
}
