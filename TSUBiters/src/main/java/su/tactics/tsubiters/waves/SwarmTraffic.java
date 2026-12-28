package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import su.tactics.tsubiters.api.MarchAlgorithm.Member;

/** Two group snapshots. No terrain reads, no reservations, no feedback from PRE iteration order. */
final class SwarmTraffic {
    private static final int PERIOD=4;
    private static final class Layer {
        final HashMap<Long,List<Member>> cells=new HashMap<>();
        Layer(List<Member> group) {
            for (var m:group) {
                var p=BlockPos.containing(m.position());
                int r=m.width()>1 ? 1 : 0;
                for(int x=-r;x<=r;x++) for(int z=-r;z<=r;z++)
                    cells.computeIfAbsent(p.offset(x,0,z).asLong(),k->new ArrayList<>()).add(m);
            }
        }
        double price(int slot,BlockPos p,int dx,int dz) {
            var occupants=cells.get(p.asLong());
            if (occupants==null) return 0;
            double cost=0;
            for(var m:occupants) if (m.slot()!=slot) {
                double along=dx*m.velocity().x+dz*m.velocity().z;
                cost+=along<-.025 ? 16 : along>.025 ? 4 : 9;
                if (cost>=24) return 24;
            }
            return cost;
        }
    }
    private Layer current,previous;
    private long sampled;
    final boolean soft;
    long skipped;
    SwarmTraffic(boolean soft) { this.soft=soft; }
    void update(long tick,List<Member> group) {
        if(current!=null && tick-sampled<PERIOD) return;
        previous=tick-sampled<2*PERIOD ? current : null;
        current=new Layer(group); sampled=tick;
    }
    double price(int slot,BlockPos from,BlockPos to,SwarmField field) {
        double total=0;
        for(int i=0;i<4 && to!=null;i++) {
            int dx=to.getX()-from.getX(),dz=to.getZ()-from.getZ();
            double now=current.price(slot,to,dx,dz);
            double value=previous==null ? now : .65*now+.35*previous.price(slot,to,dx,dz);
            total+=value*(1-.2*i);
            from=to; to=field.cheapest(to);
        }
        return Math.min(total,24);
    }
    // Vanilla doPush applies an impulse to BOTH bodies. Skip one of the two reciprocal calls
    // only for shallow contact. At a deeper overlap keep full separation in both directions.
    boolean skip(Member a,Member b) {
        if (!soft || a.slot()>=b.slot()) return false;
        double gap=(a.width()+b.width())*.5;
        if (Math.max(Math.abs(a.position().x-b.position().x),Math.abs(a.position().z-b.position().z))<gap*.85) return false;
        skipped++;
        return true;
    }
}
