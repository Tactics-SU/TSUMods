package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import su.tactics.tsubiters.route.FlatGroupRoute.Cell;

/** A bounded continuation on the live surface. Never requests a chunk or invents a landing height. */
final class WaveJourney {
    static final int LOOK = 24, LEAD = 10, RETRY = 20, MAX_POINTS = 2048;
    private static final int[] OFFSETS = {0, 3, -3, 6, -6};
    private static final int[] DISTANCES = {LOOK, 16, 10};

    interface Survey {
        BlockPos at(Cell point);
        Segment route(BlockPos from, BlockPos to, int budget);
    }
    record Segment(String status, int visited, List<BlockPos> points) {
        Segment { points = List.copyOf(points); }
        boolean found() { return "FOUND".equals(status); }
    }
    private WaveJourney() {}

    static int span(BlockPos a, BlockPos b) {
        return Math.max(Math.abs(a.getX() - b.getX()), Math.abs(a.getZ() - b.getZ()));
    }

    static int timeout(BlockPos a, BlockPos b) {
        return Math.min(WaveRules.SURFACE_TIMEOUT, WaveRules.WAVE_TIMEOUT + 12 * a.distManhattan(b));
    }

    /** The head may look beyond its last gate, never beyond the known survey. Search budgets are shared. */
    static Segment plan(Survey survey, BlockPos source, BlockPos goal, WaveRules.Box bounds) {
        int span = span(source, goal);
        if (span == 0) return new Segment("HEIGHT_MISMATCH", 0, List.of());
        int visited = 0, attempts = 0;
        String failure = "UNKNOWN";
        var tried = new HashSet<Cell>();
        // A 30-block final leg may extend beyond the next loaded chunk. Requiring its endpoint
        // now would deadlock a rolling window: no leg -> no movement -> no new ticket demand.
        // Extend the known prefix only on UNKNOWN. finalSection still requires the exact XYZ.
        if (span <= LOOK + 6) {
            var direct = survey.route(source, goal, WaveRules.MAP_BUDGET);
            if (!direct.status().equals("UNKNOWN") || span <= LEAD) return direct;
            visited = direct.visited();
            attempts++;
        }
        double dx = (goal.getX() - source.getX()) / (double) span;
        double dz = (goal.getZ() - source.getZ()) / (double) span;
        for (int step : DISTANCES) for (int offset : OFFSETS) {
            if (step >= span) continue;
            var cell = new Cell(source.getX() + (int) Math.round(dx * step - dz * offset),
                                source.getZ() + (int) Math.round(dz * step + dx * offset));
            if (!bounds.contains(cell.x(), cell.z()) || !tried.add(cell)) continue;
            var stop = survey.at(cell);
            if (stop == null || span(stop, goal) >= span) continue;
            int remaining = WaveRules.MAP_BUDGET - visited;
            if (remaining <= 0 || attempts++ >= 5) return new Segment("BUDGET", visited, List.of());
            Segment part = survey.route(source, stop, Math.min(2048, remaining));
            visited += part.visited();
            if (part.found()) return new Segment("FOUND", visited, part.points());
            failure = part.status();
        }
        return new Segment(failure, visited, List.of());
    }

    /** If the next section doubles back through a provisional waypoint, erase only
     * the unissued loop. No published goal, prefix height or cursor may change. */
    static List<BlockPos> extend(List<BlockPos> prefix, List<BlockPos> section, int published) {
        var next = append(prefix, section);
        if (!next.isEmpty() || published < 0 || published >= prefix.size()-1 || section.size()<3
                || !prefix.getLast().equals(section.getFirst())) return next;
        var index = new java.util.HashMap<BlockPos,Integer>();
        for (int i=published; i<prefix.size()-1; i++) index.put(prefix.get(i),i);
        for (int j=section.size()-2; j>0; j--) {
            var i = index.get(section.get(j));
            if (i != null) return append(prefix.subList(0,i+1), section.subList(j,section.size()));
        }
        return List.of();
    }

    /** Only the common endpoint may be shared. A failed splice never mutates the published trail. */
    static List<BlockPos> append(List<BlockPos> prefix, List<BlockPos> section) {
        if (section.size() < 2 || !prefix.isEmpty() && !prefix.getLast().equals(section.getFirst())
                || prefix.size() + section.size() - (prefix.isEmpty() ? 0 : 1) > MAX_POINTS) return List.of();
        var points = new ArrayList<>(prefix);
        points.addAll(section.subList(prefix.isEmpty() ? 0 : 1, section.size()));
        var seen = new HashSet<Cell>();
        for (var point : points) if (!seen.add(new Cell(point.getX(), point.getZ()))) return List.of();
        return List.copyOf(points);
    }
}
