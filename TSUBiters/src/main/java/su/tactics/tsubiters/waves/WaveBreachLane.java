package su.tactics.tsubiters.waves;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.breach.BreachPolicy;

/** A bounded flat passage proof, independent of world/ticket acquisition. */
final class WaveBreachLane {
    static final double REACH = .75;
    private static final double EPS = LocalSweep.CONTACT_EPS;
    enum Cell { AIR, FULL, OTHER, UNKNOWN }
    interface View {
        Cell cell(BlockPos p);
        boolean support(BlockPos p);
        boolean inside(int x, int z);
    }
    record Frame(Vec3 from, double half, double height, BlockPos goal, boolean xAxis, int sign) {
        Vec3 to() { return Vec3.atBottomCenterOf(goal); }
        double direct() { return from.distanceTo(to()); }
        double longitudinal(Vec3 p) { return xAxis ? p.x : p.z; }
        double transverse(Vec3 p) { return xAxis ? p.z : p.x; }
        BlockPos at(int axis, int cross, int y) { return xAxis ? new BlockPos(axis, y, cross) : new BlockPos(cross, y, axis); }
    }
    record Lane(boolean xAxis, int sign, int plane, int cross, int y, List<BlockPos> blocks) {
        double gap(Frame f) { return sign > 0 ? plane - f.longitudinal(f.from()) - f.half()
                : f.longitudinal(f.from()) - f.half() - (plane + 1); }
    }
    record Scan(boolean valid, List<BlockPos> remaining) {
        static Scan refuse() { return new Scan(false, List.of()); }
    }

    private WaveBreachLane() {}

    static Lane candidate(Frame f) {
        var to = f.to();
        double axis = f.longitudinal(to) - f.longitudinal(f.from()), side = f.transverse(to) - f.transverse(f.from());
        if (!(f.half() > .49 && f.half() <= .50001 && f.height() > 0 && f.height() <= 1.94
                && Math.abs(f.from().y - f.goal().getY()) <= .05 && axis * f.sign() > 1
                && Math.abs(side) <= .5 * Math.abs(axis) && f.direct() <= 12)) return null;
        double edge = f.longitudinal(f.from()) + f.sign() * f.half();
        int plane = f.sign() > 0 ? (int) Math.ceil(edge - EPS) : (int) Math.floor(edge + EPS) - 1;
        double far = f.sign() > 0 ? plane + 1 : plane;
        if ((f.longitudinal(to) - far) * f.sign() < f.half() - EPS) return null;
        double cross = f.transverse(f.from());
        int first = (int) Math.floor(cross - f.half() + EPS);
        int last = (int) Math.ceil(cross + f.half() - EPS) - 1;
        if (first > last || last - first > 1) return null;
        if (first == last && f.transverse(to) < cross) first--;
        int y = f.goal().getY();
        var cells = List.of(f.at(plane, first, y), f.at(plane, first + 1, y),
                f.at(plane, first, y + 1), f.at(plane, first + 1, y + 1));
        var lane = new Lane(f.xAxis(), f.sign(), plane, first, y, cells);
        return contact(lane, f) ? lane : null;
    }

    static boolean contact(Lane lane, Frame f) {
        double gap = lane.gap(f);
        return lane.xAxis() == f.xAxis() && lane.sign() == f.sign() && gap >= -EPS && gap <= REACH + EPS
                && f.half() > .49 && f.half() <= .50001 && f.height() > 0 && f.height() <= 1.94
                && Math.abs(f.from().y - lane.y()) <= .05;
    }

    /** Read the swept body plus both columns of the exact native-width opening. No blocks may lie outside its single layer. */
    static Scan scan(View world, Lane lane, Frame f) {
        if (!contact(lane, f) || f.direct() > 12) return Scan.refuse();
        var to = f.to();
        var from = f.from();
        double half = f.half();
        int y = lane.y();
        var occupied = new ArrayList<BlockPos>(4);
        for (var p : lane.blocks()) {
            if (!world.inside(p.getX(), p.getZ()) || !world.support(p.atY(y - 1))) return Scan.refuse();
            Cell state = world.cell(p);
            if (state == Cell.FULL) occupied.add(p);
            else if (state != Cell.AIR) return Scan.refuse();
        }
        // Cross the plane orthogonally at the actual body's lateral position. Only after the
        // trailing edge clears the far face bend towards the published goal (still no movement here).
        double far = lane.sign() > 0 ? lane.plane() + 1 : lane.plane();
        double axis = far + lane.sign() * half;
        if ((f.longitudinal(to) - axis) * lane.sign() < -EPS) return Scan.refuse();
        Vec3 across = lane.xAxis() ? new Vec3(axis, y, from.z) : new Vec3(from.x, y, axis);
        if (!clearSpan(world, lane, from, across, half) || !clearSpan(world, lane, across, to, half)) return Scan.refuse();
        return new Scan(true, List.copyOf(occupied));
    }

    private static boolean clearSpan(View world, Lane lane, Vec3 from, Vec3 to, double half) {
        int y = lane.y();
        int x0 = (int) Math.floor(Math.min(from.x, to.x) - half), z0 = (int) Math.floor(Math.min(from.z, to.z) - half);
        int x1 = (int) Math.floor(Math.max(from.x, to.x) + half), z1 = (int) Math.floor(Math.max(from.z, to.z) + half);
        if ((x1 - x0 + 1) * (z1 - z0 + 1) > 80) return false;
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            if (!LocalSweep.overlaps(from, to, half, x, z)) continue;
            if (!world.inside(x, z) || !world.support(new BlockPos(x, y - 1, z))) return false;
            for (int i = y; i <= y + 1; i++) {
                var p = new BlockPos(x, i, z);
                if (!lane.blocks().contains(p) && world.cell(p) != Cell.AIR) return false;
            }
        }
        return true;
    }

    /** Diagnostic goals only: distinct interior cells on the already-published straight leg, past the wall. */
    static List<BlockPos> diagnosticGoals(Lane lane, Frame f) {
        var points = new ArrayList<BlockPos>(3);
        int goalAxis = f.xAxis() ? f.goal().getX() : f.goal().getZ();
        int cross = f.xAxis() ? f.goal().getZ() : f.goal().getX();
        for (int i = 1; i <= 3; i++) {
            int axis = lane.plane() + lane.sign() * i;
            if ((goalAxis - axis) * lane.sign() <= 0) break;
            points.add(f.at(axis, cross, lane.y()));
        }
        return List.copyOf(points);
    }

    private record Step(BlockPos pos, int distance) {}

    /** Negative control wider than a SMALL path: diagonals at unit cost and unknown cells open, only known double cubes close.
     * This is a conservative bounded veto, not another native search and not a claim of global impossibility. */
    static boolean maybeCheapBypass(View world, Frame f) { return maybeCheapBypass(world, f, null); }

    static boolean maybeCheapBypass(View world, Frame f, Lane workingLane) {
        int limit = Math.min(20, (int) BreachPolicy.cheapLimit(f.direct()));
        BlockPos start = BlockPos.containing(f.from()).atY(f.goal().getY()), goal = f.goal();
        var visited = new HashSet<BlockPos>();
        var todo = new ArrayDeque<Step>();
        visited.add(start);
        todo.add(new Step(start, 0));
        while (!todo.isEmpty()) {
            var step = todo.removeFirst();
            if (step.pos().equals(goal)) return true;
            if (step.distance() >= limit) continue;
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dz == 0) continue;
                var q = step.pos().offset(dx, 0, dz);
                if (!world.inside(q.getX(), q.getZ()) || step.distance() + 1 + Math.max(Math.abs(q.getX() - goal.getX()),
                        Math.abs(q.getZ() - goal.getZ())) > limit || !visited.add(q)) continue;
                // A partially carved planned opening is not a different bypass.
                if (workingLane != null && workingLane.blocks().contains(q)) continue;
                if (world.cell(q) != Cell.FULL || world.cell(q.above()) != Cell.FULL) todo.addLast(new Step(q, step.distance() + 1));
            }
        }
        return false;
    }
}
