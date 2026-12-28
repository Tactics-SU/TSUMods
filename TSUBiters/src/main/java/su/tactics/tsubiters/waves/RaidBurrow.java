package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Optional working space around a SMALL route. No world access or excavation rights. */
final class RaidBurrow {
    record Section(List<BlockPos> normal, List<BlockPos> crowded) {}
    private static final Section NONE = new Section(List.of(), List.of());

    static List<BlockPos> face(List<RaidDepth.Step> steps, int i) {
        var p = steps.get(i).at();
        var d = p.subtract(steps.get(i-1).at());
        return RaidDepth.face(p, Direction.fromDelta(d.getX(), d.getY(), d.getZ()));
    }

    static boolean clearPrefix(List<RaidDepth.Step> steps, int front, int i, RaidDepth.Space map) {
        if (i < front) for (var p : face(steps,i)) if (map.bites(p) != 0) return false;
        return true;
    }

    static BlockPos waypoint(List<RaidDepth.Step> steps, int end, double x, double y, double z) {
        // Surface formation can approach the first lip from either side. Below ground
        // follow the nearest point of this floor, not a diagonal through the next elbow.
        int nearest = -1;
        double best = Double.POSITIVE_INFINITY;
        for (int i=0; i<=end; ++i) {
            var p = steps.get(i).at();
            if (p.getY() < y-.6) { end = i; break; }
            if (p.getY() > y+.6 || Math.abs(steps.getFirst().at().getY()-y)<.6) continue;
            double dx=p.getX()-x, dz=p.getZ()-z, dist=dx*dx+dz*dz;
            if (dist <= best) { best=dist; nearest=i; }
        }
        if (nearest < 0) return steps.get(end).at();
        return steps.get(Math.min(end, nearest + (best <= .36 ? 1 : 0))).at();
    }

    static List<Section> sections(RaidDepth.Route route) {
        var steps = route.steps();
        var protectedCells = new HashSet<BlockPos>();
        for (var step : steps) for (var p : RaidDepth.face(step.at(), Direction.DOWN)) {
            protectedCells.add(p.below()); // Never undermine a ledge just to widen the bore.
            protectedCells.add(p);
            protectedCells.add(p.above());
        }
        var result = new ArrayList<Section>(steps.size());
        result.add(NONE);
        int surface = steps.getFirst().at().getY();
        for (int i = 1; i < steps.size(); ++i) {
            var p = steps.get(i).at();
            var prev = steps.get(i-1).at();
            boolean down = p.getY() != prev.getY();
            if (p.getY() > surface-3 || steps.get(i).cut().isEmpty()) {
                result.add(NONE);
                continue;
            }
            // Fixed world axes: traversing the same gallery backwards does not mirror it.
            boolean alongX = !down && p.getX() != prev.getX();
            int axis = down ? p.getY() : alongX ? p.getX() : p.getZ();
            int side = alongX ? p.getZ() : p.getX();
            int phase = Math.floorMod(axis + side*3 + (down ? p.getZ() : p.getY()), 9);
            boolean bend = false;
            if (i+1 < steps.size()) {
                var next = steps.get(i+1).at();
                bend = !p.subtract(prev).equals(next.subtract(p));
            }
            var normal = new LinkedHashSet<BlockPos>();
            var extra = new LinkedHashSet<BlockPos>();
            for (int sign : new int[]{-1,1}) {
                int edge = sign < 0 ? -2 : 1;
                boolean pocket = sign < 0 ? phase >= 2 && phase <= 5 : phase >= 5 && phase <= 7;
                var target = bend || pocket ? normal : extra;
                for (int h = 0; h <= 1; ++h) {
                    var cell = down ? p.offset(edge,0,h-1) : alongX ? p.offset(0,h,edge) : p.offset(edge,h,0);
                    target.add(cell);
                }
            }
            if (!down) {
                int crown = phase < 5 ? -1 : 0;
                normal.add(alongX ? p.offset(0,2,crown) : p.offset(crown,2,0));
                if (bend || phase == 4 || phase == 5)
                    normal.add(alongX ? p.offset(0,2,~crown) : p.offset(~crown,2,0));
            }
            normal.removeAll(protectedCells);
            extra.removeAll(protectedCells);
            result.add(new Section(List.copyOf(normal), List.copyOf(extra)));
        }
        return List.copyOf(result);
    }
}
