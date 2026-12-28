package su.tactics.tsubiters.breach;

import java.util.IdentityHashMap;

/** Geometry and work thresholds, independent of Minecraft so they can be checked offline. */
public final class BreachPolicy {
    private static final double EPS = 1e-6;

    private BreachPolicy() {}

    /** The centre segment enters a cell expanded by the actor's half-width. */
    static boolean sweeps(double x, double z, double dx, double dz, double half, int cellX, int cellZ) {
        double x0 = cellX - half + EPS, x1 = cellX + 1 + half - EPS;
        double z0 = cellZ - half + EPS, z1 = cellZ + 1 + half - EPS;
        if (dx == 0 && (x <= x0 || x >= x1) || dz == 0 && (z <= z0 || z >= z1)) return false;
        double a = dx == 0 ? 0 : (x0 - x) / dx, b = dx == 0 ? 1 : (x1 - x) / dx;
        double c = dz == 0 ? 0 : (z0 - z) / dz, d = dz == 0 ? 1 : (z1 - z) / dz;
        return Math.max(0, Math.max(Math.min(a, b), Math.min(c, d)))
                <= Math.min(1, Math.min(Math.max(a, b), Math.max(c, d)));
    }

    /** Nearest perpendicular strip with the same integer footprint as WalkNodeEvaluator. */
    static boolean navigationStrip(double crossAtPlane, int columns, int cellCross) {
        int base = (int) Math.floor(crossAtPlane - (columns - 1) * .5);
        return cellCross >= base && cellCross < base + columns;
    }

    static boolean expensive(double direct, double detour) { return detour > cheapLimit(direct); }

    public static double cheapLimit(double direct) { return Math.max(direct + 5, direct * 1.65); }

    /** Old damage is available only after a worker from the preceding tick confirms the same intent. */
    static final class Workers<A, I> {
        private IdentityHashMap<A, I> previous = new IdentityHashMap<>(), current = new IdentityHashMap<>();
        private long tick = Long.MIN_VALUE;
        private boolean continuing;

        boolean admit(long now, A actor, I intent) {
            if (tick != now) {
                var reusable = previous;
                previous = current;
                current = reusable;
                current.clear();
                continuing = previous.isEmpty();
                tick = now;
            }
            if (!continuing && !intent.equals(previous.get(actor))) return false;
            continuing = true;
            current.put(actor, intent);
            return true;
        }
    }

    public static final class Work {
        private final long ready;
        private final int required;
        private int done;

        public Work(long now, float hardness) {
            required = Math.max(4, (int) Math.ceil(4 + 4 * (double) hardness));
            ready = now + 8 + (long) Math.min(22, Math.ceil(3 * (double) hardness));
        }

        public boolean strike(long now) {
            if (done < required) ++done;
            return done >= required && now >= ready;
        }

        public int stage() {
            return Math.min(9, (int) (10L * done / required));
        }
    }
}
