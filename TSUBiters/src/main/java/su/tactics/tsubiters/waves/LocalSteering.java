package su.tactics.tsubiters.waves;

import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.api.MarchAlgorithm;

/** Group-local steering. The long-distance search and final collision approval stay in the engine. */
final class LocalSteering implements MarchAlgorithm {
    enum Mode { FLOW_FIELD, BOIDS, HYBRID }
    private final Mode mode;
    private final LinkedHashMap<Integer,Field> fields = new LinkedHashMap<>();
    private long builtAt = Long.MIN_VALUE;
    private int revision = -1;

    LocalSteering(Mode mode) { this.mode=mode; }

    private Field field(Step s, Terrain terrain) {
        if (revision!=s.revision()) { fields.clear(); revision=s.revision(); }
        Field f=fields.get(s.cursor());
        if (f!=null && s.tick()-f.tick<12) return f;
        // One 13x13 survey per group tick at most, shared by every member pursuing this gate.
        if (builtAt==s.tick()) return null;
        builtAt=s.tick();
        f=new Field(s,terrain);
        fields.put(s.cursor(),f);
        if (fields.size()>8) fields.pollFirstEntry();
        return f;
    }

    @Override public Vec3 steer(Step s,Terrain terrain) {
        var self=s.member(); var pos=self.position(); var base=s.classic();
        // Keep K's physical handoff on the lip itself. Never round a turn from the wrong height.
        if (pos.y!=base.y || s.turn() && pos.distanceToSqr(Vec3.atBottomCenterOf(s.gate()))<2.25) return base;
        if (mode!=Mode.BOIDS) {
            var f=field(s,terrain);
            var direction=f==null ? null : f.aim(pos);
            if (direction!=null && (direction.x-pos.x)*s.dx()+(direction.z-pos.z)*s.dz()>=0) base=direction;
        }
        return mode==Mode.FLOW_FIELD ? base : flock(s,base);
    }

    // Separation, mean neighbour velocity and cohesion. Retain the component along
    // the chosen path; a distant tail must not drag the front backwards.
    private static Vec3 flock(Step s,Vec3 base) {
        var self=s.member(); var pos=self.position();
        double vx=base.x-pos.x, vz=base.z-pos.z, length=Math.hypot(vx,vz);
        if (length<.45 || base.y!=pos.y) return base;
        double nx=-vz/length,nz=vx/length;
        int count=0;
        double separate=0,align=0,centre=0;
        for (var peer:s.group()) {
            if (peer.slot()==self.slot() || Math.abs(peer.position().y-pos.y)>1) continue;
            double dx=peer.position().x-pos.x,dz=peer.position().z-pos.z;
            double d2=dx*dx+dz*dz;
            if (d2>25) continue;
            double side=dx*nx+dz*nz;
            double space=(peer.width()+self.width())*.5+.65;
            if (d2<space*space) {
                double d=Math.sqrt(d2);
                double sign=Math.abs(side)<.03 ? Integer.signum(self.slot()-peer.slot()) : -side/d;
                separate+=sign*(space-d);
            }
            centre+=side;
            align+=(peer.velocity().x-self.velocity().x)*nx+(peer.velocity().z-self.velocity().z)*nz;
            count++;
        }
        if (count==0) return base;
        double shift=Math.clamp(1.05*separate+(1.6*align+.075*centre)/count,-.95,.95);
        var aim=base.add(nx*shift,0,nz*shift);
        double lateral=(aim.z-s.gate().getZ()-.5)*s.dx()-(aim.x-s.gate().getX()-.5)*s.dz();
        return Math.abs(lateral)<=s.halfWidth() ? aim : base;
    }

    /** Reverse Dijkstra. Multiple connected, level exit cells form a front instead of a point. */
    static final class Field {
        static final int R=6, N=2*R+1, INF=Integer.MAX_VALUE;
        private static final int[] DX={1,-1,0,0}, DZ={0,0,1,-1};
        private final int[] floor=new int[N*N], cost=new int[N*N], next=new int[N*N];
        private final int x0,z0;
        private record Node(int i,int cost) {}
        final long tick;

        Field(Step s,Terrain map) {
            tick=s.tick(); x0=s.gate().getX()-R; z0=s.gate().getZ()-R;
            Arrays.fill(cost,INF); Arrays.fill(next,-1);
            for(int i=0;i<floor.length;i++) floor[i]=map.floor(x0+i%N,z0+i/N);
            int goal=R*N+R;
            if (floor[goal]!=s.gate().getY()) return;
            var open=new PriorityQueue<>(Comparator.comparingInt(Node::cost).thenComparingInt(Node::i));
            cost[goal]=0;open.add(new Node(goal,0));
            if (!s.turn()) for(int sign:new int[]{-1,1}) for(int d=1;d<=Math.min(R,s.halfWidth()-.3);d++) {
                int i=goal+sign*d*(s.dx()*N-s.dz());
                if (floor[i]!=floor[goal]) break;
                cost[i]=0;open.add(new Node(i,0));
            }
            while(!open.isEmpty()) {
                Node n=open.remove(); int i=n.i();
                if (n.cost()!=cost[i]) continue;
                for(int k=0;k<4;k++) {
                    int x=i%N+DX[k],z=i/N+DZ[k];
                    if (x<0 || x>=N || z<0 || z>=N) continue;
                    int j=z*N+x;
                    if (floor[j]==Terrain.NO_FLOOR || Math.abs(floor[i]-floor[j])>1) continue;
                    int g=cost[i]+1+Math.abs(floor[i]-floor[j]);
                    if (g>=cost[j]) continue;
                    cost[j]=g;next[j]=i;open.add(new Node(j,g));
                }
            }
        }
        Vec3 aim(Vec3 pos) {
            int x=(int)Math.floor(pos.x)-x0,z=(int)Math.floor(pos.z)-z0;
            if (x<0 || x>=N || z<0 || z>=N) return null;
            int i=z*N+x,j=next[i];
            if (j<0 || floor[i]!=pos.y || floor[j]!=pos.y) return null;
            // Look ahead at most two collinear cells. Preserve the current lane on straight runs.
            int k=next[j];
            if (k>=0 && k-j==j-i && floor[k]==floor[i]) j=k;
            int dx=j%N-i%N,dz=j/N-i/N;
            return new Vec3(dx==0 ? pos.x : x0+j%N+.5,pos.y,dz==0 ? pos.z : z0+j/N+.5);
        }
    }
}
