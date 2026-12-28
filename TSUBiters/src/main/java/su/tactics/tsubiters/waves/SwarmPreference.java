package su.tactics.tsubiters.waves;

import java.util.HashMap;
import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;
import su.tactics.tsubiters.api.MarchAlgorithm;

/** Group local. Only ranks downhill edges supplied by SwarmField; no random walk on open ground. */
final class SwarmPreference implements MarchAlgorithm.Corridor {
    static final int LIMIT=10; // one flat block in total per section, not per decision
    private final HashMap<Integer,Memory> members=new HashMap<>();
    long forks,alternatives;
    final SwarmTraffic traffic;
    SwarmPreference() { traffic=null; }
    SwarmPreference(boolean soft) { traffic=new SwarmTraffic(soft); }

    private static final class Memory {
        final int side, allowance;
        final double steps, inertia, crowd;
        BlockPos at, target;
        int cursor=-1, spent, pending;
        Memory(int slot) {
            var r=new SplittableRandom(slot);
            side=r.nextBoolean()?1:-1;
            allowance=r.nextInt(LIMIT+1);
            steps=r.nextDouble(-2,4);
            inertia=r.nextDouble(2,7);
            crowd=r.nextDouble(.5,1.5); // weight for the separate occupancy layer
        }
    }

    @Override public int choose(MarchAlgorithm.FieldStep s) { return choose(s,null); }
    int choose(MarchAlgorithm.FieldStep s,SwarmField field) {
        boolean occupied=traffic!=null && field!=null;
        if (occupied) traffic.update(s.tick(),s.group());
        int slot=s.member().slot();
        var m=members.computeIfAbsent(slot,Memory::new);
        var cell=s.cell(); var edges=s.choices();
        if (s.cursor()!=m.cursor) {
            m.cursor=s.cursor(); m.spent=0; m.at=m.target=null;
        }
        // Do not reroll while approaching the edge. A changed field can revoke it.
        if (cell.equals(m.at)) {
            for (int i=0;i<edges.size();i++) if (edges.get(i).to().equals(m.target)
                    && edges.get(i).total()-s.cost()<=m.allowance-m.spent) {
                m.pending=edges.get(i).total()-s.cost();
                return i;
            }
        } else if (cell.equals(m.target)) {
            // Charge only the accepted transition, never a repeated PRE in the same cell.
            m.spent+=m.pending;
        }
        int pick=0;
        if (edges.size()>1 && edges.get(1).total()-s.cost()<=m.allowance-m.spent) {
            forks++;
            int hx=0,hz=0;
            if (cell.equals(m.target)) {
                hx=cell.getX()-m.at.getX(); hz=cell.getZ()-m.at.getZ();
            }
            // Stable Gumbel-max draw per fork, independent of tick, UUID and iteration of members.
            var rng=new SplittableRandom(cell.asLong() ^ (0x9e3779b97f4a7c15L*slot));
            double best=Double.NEGATIVE_INFINITY;
            for (int i=0;i<edges.size();i++) {
                var e=edges.get(i);
                int extra=e.total()-s.cost();
                if (extra>m.allowance-m.spent) break;
                int dx=e.to().getX()-cell.getX(), dz=e.to().getZ()-cell.getZ();
                int turn=hx*dz-hz*dx;
                double score=-extra + m.inertia*(hx*dx+hz*dz) + 3*m.side*turn
                        - (e.step()>10 ? m.steps : 0) - 3*Math.log(-Math.log(Math.max(Double.MIN_VALUE,rng.nextDouble())));
                if (occupied) score-=m.crowd*traffic.price(slot,cell,e.to(),field);
                if (score>best) { best=score; pick=i; }
            }
            if (pick!=0) alternatives++;
        }
        m.at=cell; m.target=edges.get(pick).to(); m.pending=edges.get(pick).total()-s.cost();
        return pick;
    }
}
