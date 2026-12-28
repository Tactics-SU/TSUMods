package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;

/** Reverse shortest paths on a single size-specific corridor. No Level or entity retained. */
final class SwarmField {
    enum Status { READY, CLOSED, UNKNOWN, BUDGET }
    private record Visit(int cell,int distance) {}
    record Choice(BlockPos to,int step,int total) {}
    private static final int[] DX={1,0,-1,0}, DZ={0,1,0,-1};
    private static final int INF=Integer.MAX_VALUE;
    final SwarmCorridor section;
    final double half,height;
    final Status status;
    private final BlockPos[] positions;
    private final byte[] weights;
    private final int[] costs;
    private boolean missing;
    private int visits;
    int visits() { return visits; }

    SwarmField(SwarmCorridor section, SurfaceSweep.Access view, double half,double height,int budget) {
        this.section=section;
        this.half=half;
        this.height=height;
        int size=section.bounds.width()*section.bounds.depth();
        positions=new BlockPos[size];
        weights=new byte[size*4];
        costs=new int[size];
        java.util.Arrays.fill(costs,INF);
        status=build(view,budget);
    }

    private static boolean unknown(Check c) {
        return c==Check.WINDOW || c==Check.UNKNOWN || c==Check.NOT_TICKING;
    }

    private Status build(SurfaceSweep.Access view,int budget) {
        var b=section.bounds;
        if (budget<=0) return Status.BUDGET;
        for (int z=b.z();z<b.z()+b.depth();z++) for (int x=b.x();x<b.x()+b.width();x++) {
            if (!section.contains(x,z)) continue;
            var col=view.column(x,z);
            missing |= unknown(col.check());
            if (col.check()==Check.OK && col.clear()>=height) positions[section.index(x,z)]=new BlockPos(x,col.y(),z);
        }
        var queue=new PriorityQueue<>(Comparator.comparingInt(Visit::distance).thenComparingInt(Visit::cell));
        for (var p:section.exits(view,half,height)) {
            int i=section.index(p.getX(),p.getZ());
            costs[i]=0;
            queue.add(new Visit(i,0));
        }
        while (!queue.isEmpty()) {
            var current=queue.remove();
            int i=current.cell;
            if (costs[i]!=current.distance) continue;
            if (visits==budget) return Status.BUDGET;
            visits++;
            BlockPos to=positions[i];
            // Evaluate predecessor -> settled cell, not the opposite movement.
            for (int d=0;d<4;d++) {
                int x=to.getX()-DX[d], z=to.getZ()-DZ[d];
                if (!section.contains(x,z)) continue;
                int j=section.index(x,z);
                BlockPos from=positions[j];
                if (from==null || Math.abs(from.getY()-to.getY())>1) continue;
                Check pass=view.step(from,to,half,height);
                missing |= unknown(pass);
                if (pass==Check.BUDGET) return Status.BUDGET;
                if (pass!=Check.OK) continue;
                int step=10+(to.getY()>from.getY()?12:to.getY()<from.getY()?6:0);
                weights[4*j+d]=(byte)step;
                int cost=current.distance+step;
                if (cost>=costs[j]) continue;
                costs[j]=cost;
                queue.add(new Visit(j,cost));
            }
        }
        return visits==0 ? (missing?Status.UNKNOWN:Status.CLOSED) : Status.READY;
    }

    int cost(BlockPos p) {
        if (status!=Status.READY || !section.contains(p.getX(),p.getZ())) return INF;
        int i=section.index(p.getX(),p.getZ());
        return p.equals(positions[i]) ? costs[i] : INF;
    }
    BlockPos steeringCell(net.minecraft.world.phys.Vec3 pose) {
        var feet=BlockPos.containing(pose);
        if (at(feet)==Status.READY) return feet;
        var lower=feet.below();
        if (at(lower)!=Status.READY) return feet;
        // A body can ride a parallel step while its centre is over the lower lane.
        // Prefer an actual lateral support, never the riser behind a descent.
        double offset=section.dx!=0 ? pose.z-feet.getZ()-.5 : pose.x-feet.getX()-.5;
        if (Math.abs(offset)+half>.5+LocalSweep.CONTACT_EPS) {
            int side=offset>0 ? 1 : -1;
            var support=feet.offset(section.dx!=0 ? 0 : side,0,section.dx!=0 ? side : 0);
            if (at(support)==Status.READY) return support;
        }
        // Only project the hint; sweep and gate still use the real pose.
        return lower;
    }
    Status at(BlockPos p) {
        if (status!=Status.READY) return status;
        return cost(p)!=INF ? Status.READY : missing ? Status.UNKNOWN : Status.CLOSED;
    }
    BlockPos cheapest(BlockPos p) {
        int here=cost(p);
        if(here==INF || here==0) return null;
        int i=section.index(p.getX(),p.getZ());
        for(int d=0;d<4;d++) {
            int step=weights[4*i+d];
            if(step==0) continue;
            int j=section.index(p.getX()+DX[d],p.getZ()+DZ[d]);
            if(costs[j]==here-step) return positions[j];
        }
        return null;
    }
    List<Choice> choices(BlockPos p) {
        int here=cost(p);
        if (here==INF || here==0) return List.of();
        var out=new ArrayList<Choice>(4);
        int i=section.index(p.getX(),p.getZ());
        for (int d=0;d<4;d++) {
            int step=weights[4*i+d];
            if (step==0) continue;
            int j=section.index(p.getX()+DX[d],p.getZ()+DZ[d]);
            if (costs[j]<here) out.add(new Choice(positions[j],step,costs[j]+step));
        }
        out.sort(Comparator.comparingInt(Choice::total));
        return List.copyOf(out);
    }
}
