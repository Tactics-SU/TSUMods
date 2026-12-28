package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** One incremental local action search per objective, not per worker. Integer XZ is the
 * centre of a 2x2 shaft for SMALL; Y denotes feet. A plan is never a strike permit. */
final class RaidDepth {
    interface Space {
        // 0 clear, positive remaining bites, -1 closed, -2 unreadable
        int bites(BlockPos cell);
    }
    record Step(BlockPos at, List<BlockPos> cut) {}
    record Route(List<Step> steps, long ticks) {}
    private record Node(BlockPos at, Node parent, List<BlockPos> cut, long cost, int h) {}
    private static final Direction[] MOVES = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final int LIMIT = 2400, WALK = 6, DROP = 2;
    private final BlockPos start, goal;
    private final HashMap<BlockPos,Integer> samples = new HashMap<>();
    private final HashMap<BlockPos,Long> best = new HashMap<>();
    private final PriorityQueue<Node> open = new PriorityQueue<>(Comparator.<Node>comparingLong(n -> n.cost + n.h)
            .thenComparingInt(Node::h).thenComparing(Node::at));
    private int visited;
    private boolean done;
    private Route route;

    RaidDepth(BlockPos start, BlockPos goal) {
        this.start = start.immutable();
        this.goal = goal.immutable();
        if (goal.getY() >= start.getY() || start.getY() - goal.getY() > 12 || !local(goal)) done = true;
        else add(this.start, null, List.of(), 0);
    }
    boolean done() { return done; }
    Route route() { return route; }
    private boolean local(BlockPos p) {
        return Math.abs(p.getX()-start.getX()) <= 12 && Math.abs(p.getZ()-start.getZ()) <= 12
                && between(p.getX(), start.getX(), goal.getX()) && between(p.getZ(), start.getZ(), goal.getZ());
    }
    private static boolean between(int v, int a, int b) {
        return v >= Math.min(a,b)-4 && v <= Math.max(a,b)+5;
    }
    private int distance(BlockPos p) {
        return Math.max(0, Math.abs(2*(p.getX()-goal.getX())-1)/2)
                + Math.abs(2*(p.getZ()-goal.getZ())-1)/2;
    }
    private void add(BlockPos p, Node parent, List<BlockPos> cut, long cost) {
        if (best.getOrDefault(p, Long.MAX_VALUE) <= cost) return;
        best.put(p, cost);
        open.add(new Node(p, parent, cut, cost, WALK*Math.max(0,distance(p)-1) + DROP*(p.getY()-goal.getY())));
    }
    private int cell(Space map, BlockPos p) {
        if (p.equals(goal)) return -1;
        return samples.computeIfAbsent(p, map::bites);
    }
    // Only the newly swept face costs work, not the overlap with the previous body.
    static List<BlockPos> face(BlockPos p, Direction d) {
        var out = new ArrayList<BlockPos>(4);
        for (int i=0; i<2; ++i) for (int j=0; j<2; ++j) {
            out.add(switch (d.getAxis()) {
                case Y -> p.offset(i-1, 0, j-1);
                case X -> p.offset(d == Direction.WEST ? -1 : 0, j, i-1);
                case Z -> p.offset(i-1, j, d == Direction.NORTH ? -1 : 0);
            });
        }
        return out;
    }
    void advance(Space map, int budget) {
        while (!done && budget-- > 0) {
            Node n = open.poll();
            if (n == null || ++visited > LIMIT) { done=true; return; }
            var p = n.at;
            if (best.get(p) != n.cost) continue;
            if (n.parent == null) {
                for (var c : face(p, Direction.DOWN)) if (cell(map,c)!=0 || cell(map,c.above())!=0) { done=true; return; }
            }
            boolean supported=false, unknown=false;
            for (var c : face(p.below(), Direction.DOWN)) {
                int v=cell(map,c);
                unknown |= v == -2;
                supported |= v != 0;
            }
            if (unknown) continue;
            if (supported && p.getY()==goal.getY() && distance(p)==1) {
                var steps = new ArrayList<Step>();
                for (var a=n; a!=null; a=a.parent) steps.add(new Step(a.at,a.cut));
                Collections.reverse(steps);
                route=new Route(List.copyOf(steps),n.cost);
                done=true;
                return;
            }
            next: for (Direction d : MOVES) {
                boolean down=d==Direction.DOWN;
                if (!down && !supported) continue; // never walk sideways in mid-air
                BlockPos q=p.relative(d);
                if (!local(q) || q.getY()<goal.getY() || q.getY()>start.getY()) continue;
                long cost=n.cost+(down ? DROP : WALK);
                if (best.getOrDefault(q,Long.MAX_VALUE)<=cost) continue;
                var cut=new ArrayList<BlockPos>();
                for (var c : face(q,d)) {
                    int bites=cell(map,c);
                    if (bites<0) continue next;
                    if (bites==0) continue;
                    cut.add(c);
                    // Serial estimate, no speculative helpers. Include recovery between cells.
                    cost+=(long)bites*RaidAssault.PERIOD;
                }
                add(q,n,List.copyOf(cut),cost);
            }
        }
    }
}
