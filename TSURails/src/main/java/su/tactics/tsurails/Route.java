package su.tactics.tsurails;

import java.util.Set;

/** Heading is the direction of travel, never the camera direction. An unconnected exit is not a route. */
public final class Route {
    private Route() {}
    public enum Heading { NORTH, EAST, SOUTH, WEST;
        public Heading turn(int quarters) { return values()[Math.floorMod(ordinal()+quarters,4)]; }
    }
    public static Heading exit(Heading heading, Set<Heading> available, int side, Heading planned) {
        if (planned != null) return available.contains(planned) && planned != heading.turn(2) ? planned : null;
        Heading wish = heading.turn(Integer.signum(side));
        if (available.contains(wish)) return wish;
        if (available.contains(heading)) return heading;
        Heading only = null;
        for (Heading h : available) if (h != heading.turn(2)) { if (only != null) return null; only=h; }
        return only;
    }
}
