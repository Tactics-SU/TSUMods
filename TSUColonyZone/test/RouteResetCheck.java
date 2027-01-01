package su.tactics.tsucolonyzone;

import com.minecolonies.core.entity.pathfinding.pathresults.PathResult;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Standalone checks against the candidate and pinned APIs; no world or mod bootstrap. */
public final class RouteResetCheck {
    private static final AABB ZONE = new AABB(3, 0, 0, 5, 2, 1);
    private static final Vec3 WEST = new Vec3(.5, 0, .5);
    private static final Vec3 EAST = new Vec3(6.5, 0, .5);
    private static final RouteReset.Selection MARK = new RouteReset.Selection(null, null, new BlockPos(3, 0, 0), ZONE);

    public static void main(String[] args) {
        geometry();
        pending();
        riding();
        System.out.println("RouteResetCheck: geometry, pending jobs and dismount identity passed");
    }

    private static void geometry() {
        yes(hit(WEST, path(new Node(7, 0, 0))), "segment crosses with both ends outside");
        no(hit(new Vec3(.5, 0, 2.5), path(new Node(7, 0, 2))), "neighboring route clear");
        yes(hit(new Vec3(.5, 0, 1.5), path(new Node(7, 0, 1))), "width plus steering margin");
        no(hit(WEST, path(new Node(7, 0, 7))), "diagonal only overlaps a corner of the sweep bounds");
        no(hit(new Vec3(.5, 2, .5), path(new Node(7, 2, 0))), "separate height / boundary touch");

        Path alreadyPassed = path(new Node(3, 0, 0), new Node(7, 0, 0));
        alreadyPassed.setNextNodeIndex(1);
        no(hit(EAST, alreadyPassed), "ignore previously traversed node and its incoming segment");
        alreadyPassed.setNextNodeIndex(2);
        no(hit(WEST, alreadyPassed), "completed route has no remaining segment");
        no(hit(new Vec3(3.5, 0, .5), path(new Node(6, 0, 0))), "allow leaving from inside");
        no(hit(new Vec3(3.5, 0, 1.5), path(new Node(6, 0, 1))), "allow departure from steering margin");
        yes(hit(new Vec3(3.5, 0, .5), path(new Node(6, 0, 0), new Node(3, 0, 0))), "exit does not excuse re-entry");
    }

    private static void pending() {
        var checks = new RouteReset.Checks();
        PathResult<?> original = new PathResult<>(), newer = new PathResult<>();
        Path crossing = path(new Node(7, 0, 0)), clear = path(new Node(7, 0, 3));
        checks.mark(original, null, MARK);
        no(checks.rejectBeforeAccept(newer, false, unused -> { throw new AssertionError("checked a newer job"); }), "new job unchanged");
        yes(checks.rejectBeforeAccept(original, false, s -> hit(WEST, crossing)), "reject marked crossing before accept");
        yes(checks.empty(), "consume the mark once");
        checks.mark(original, null, MARK);
        no(checks.rejectBeforeAccept(original, false, s -> hit(new Vec3(.5, 0, 3.5), clear)), "accept noncrossing result unchanged");
        yes(checks.empty(), "no mark left after accepting clear result");
    }

    private static void riding() {
        var checks = new RouteReset.Checks();
        PathResult<?> job = new PathResult<>(), replacement = new PathResult<>();
        Path active = path(new Node(7, 0, 0)), newerPath = path(new Node(7, 0, 0));
        checks.mark(job, active, MARK);
        no(checks.rejectAfterDismount(job, active, true, unused -> { throw new AssertionError("checked while mounted"); }), "never stop rider");
        no(checks.rejectAfterDismount(job, active, false, s -> hit(EAST, active)), "intersection passed during ride");
        yes(checks.empty(), "consume on dismount");

        checks.mark(job, active, MARK);
        yes(checks.rejectAfterDismount(job, active, false, s -> hit(WEST, active)), "same route still crosses after dismount");
        checks.mark(job, active, MARK);
        no(checks.rejectAfterDismount(job, newerPath, false, unused -> true), "never reset a newer Path object");
        checks.mark(job, active, MARK);
        no(checks.rejectAfterDismount(replacement, active, false, unused -> true), "never reset a newer result even with the same Path");

        checks.mark(job, null, MARK);
        no(checks.rejectBeforeAccept(job, true, unused -> false), "clear pending result must not mark a rider");
        checks.bindAccepted(job, active);
        yes(checks.empty(), "no dismount mark for clear result");

        checks.mark(job, null, MARK);
        no(checks.rejectBeforeAccept(job, true, s -> hit(WEST, active)), "crossing pending result must not dismount the rider");
        checks.bindAccepted(job, newerPath);
        yes(checks.matches(job, newerPath), "mark transfers to installed Path, not worker Path");
        yes(checks.rejectAfterDismount(job, newerPath, false, s -> hit(WEST, newerPath)), "transferred mark checks remaining installed path");
    }

    private static Path path(Node... nodes) {
        var last = nodes[nodes.length - 1];
        return new Path(List.of(nodes), new BlockPos(last.x, last.y, last.z), true);
    }
    private static boolean hit(Vec3 feet, Path path) { return PathPolicy.blocksRemainingPath(path, feet, .30, 1.4, ZONE); }
    private static void yes(boolean value, String test) { if (!value) throw new AssertionError(test); }
    private static void no(boolean value, String test) { yes(!value, test); }
}
