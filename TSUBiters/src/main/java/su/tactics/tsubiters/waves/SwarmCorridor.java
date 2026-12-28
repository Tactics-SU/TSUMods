package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;

/** A bounded slice of the strategic trail, not a series of per-actor obligations.
 * This mask permits survey, never MOVE. Actual height comes from each column. */
final class SwarmCorridor {
    static final int RADIUS = 8, WIDTH = 6, LENGTH = 12;
    final int revision, cursor, end, dx, dz;
    final boolean terminal;
    final BlockPos gate;
    final WaveRules.Box bounds;
    private final boolean[] mask;

    SwarmCorridor(List<BlockPos> trail, int revision, int cursor, boolean finalSection) {
        if (cursor<1 || cursor>=trail.size()) throw new IllegalArgumentException("corridor cursor");
        this.cursor=cursor;
        this.revision=revision;
        int last=cursor-1, length=0;
        BlockPos start=trail.get(last);
        int x0=start.getX(), x1=x0, z0=start.getZ(), z1=z0;
        int rejoin=-1;
        while (last+1<trail.size() && (length<LENGTH || last<rejoin)) {
            BlockPos p=trail.get(last), q=trail.get(++last);
            int x=q.getX(), z=q.getZ();
            int leg=Math.abs(x-p.getX())+Math.abs(z-p.getZ());
            if (leg<1 || leg>WaveRules.MAX_LEG || x!=p.getX() && z!=p.getZ())
                throw new IllegalArgumentException("non-cardinal or oversized leg");
            x0=Math.min(x0,x); x1=Math.max(x1,x); z0=Math.min(z0,z); z1=Math.max(z1,z);
            length+=leg;
            // Do not turn the short lateral leg of a bypass into a mandatory gate.
            // Only use a known rectangular return onto the original axis.
            if (length>=LENGTH && rejoin<0 && last+2<trail.size()) {
                var across=trail.get(last+1);
                var back=trail.get(last+2);
                int ax=Integer.signum(p.getX()-start.getX()), az=Integer.signum(p.getZ()-start.getZ());
                int forward=WaveJourney.span(q,across);
                if (Math.abs(ax)+Math.abs(az)==1 && (x-p.getX())*ax+(z-p.getZ())*az==0
                        && forward>0 && forward<=WaveRules.MAX_LEG
                        && across.equals(q.offset(ax*forward,0,az*forward))
                        && back.equals(p.offset(ax*forward,0,az*forward)) && p.getY()==q.getY())
                    rejoin=last+2;
            }
        }
        end=last;
        terminal=finalSection && end==trail.size()-1;
        gate=trail.get(end).immutable();
        BlockPos prev=trail.get(end==rejoin ? end-3 : end-1);
        dx=Integer.signum(gate.getX()-prev.getX());
        dz=Integer.signum(gate.getZ()-prev.getZ());
        bounds=new WaveRules.Box(x0-RADIUS,z0-RADIUS,x1-x0+2*RADIUS+1,z1-z0+2*RADIUS+1);
        mask=new boolean[bounds.width()*bounds.depth()];
        for (int i=cursor;i<=end;i++) {
            BlockPos p=trail.get(i-1), q=trail.get(i);
            for (int z=Math.min(p.getZ(),q.getZ())-RADIUS; z<=Math.max(p.getZ(),q.getZ())+RADIUS; z++)
                for (int x=Math.min(p.getX(),q.getX())-RADIUS; x<=Math.max(p.getX(),q.getX())+RADIUS; x++)
                    mask[index(x,z)]=true;
        }
    }

    int index(int x,int z) { return (z-bounds.z())*bounds.width()+x-bounds.x(); }
    boolean contains(int x,int z) { return bounds.contains(x,z) && mask[index(x,z)]; }

    /** Several independent standing positions, including a lower bypass. The final
     * machine approach is still governed by the real arrival test. */
    List<BlockPos> exits(SurfaceSweep.Access terrain,double half,double height) {
        var result=new ArrayList<BlockPos>();
        int radius=terminal ? 0 : WIDTH;
        for (int lane=-radius; lane<=radius; lane++) {
            int x=gate.getX()-lane*dz, z=gate.getZ()+lane*dx;
            var col=terrain.column(x,z);
            if (col.check()!=Check.OK || terminal && col.y()!=gate.getY()) continue;
            var p=new BlockPos(x,col.y(),z);
            var feet=Vec3.atBottomCenterOf(p);
            if (SurfaceSweep.span(terrain,half,height,feet,feet,null,-1,-1)==Check.OK) result.add(p);
        }
        return List.copyOf(result);
    }

    /** A missed gate (e.g. inertia during a field wait) needs a fresh approach,
     * not a permanent aim on the far side. Align lateral arrivals upstream too. */
    Vec3 exitAim(Vec3 from,BlockPos exit) {
        var feet=Vec3.atBottomCenterOf(exit);
        double x=from.x-feet.x, z=from.z-feet.z;
        double lead=x*dx+z*dz>=0 || Math.abs(x*dz-z*dx)>.45 ? -.32 : .32;
        return feet.add(lead*dx,0,lead*dz);
    }

    /** Evidence for an issued exit on a connected branch. The caller also checks
     * identity of the consumed permit, ownership, grounded POST and live pose. */
    boolean crossed(int currentRevision,int currentCursor,long issued,long post,long tick,
                    Vec3 before,Vec3 after,BlockPos exit,WaveFlow.Sweep live) {
        if (terminal || revision!=currentRevision || cursor!=currentCursor || issued!=post || post!=tick-1
                || Math.abs(after.y-exit.getY())>LocalSweep.CONTACT_EPS || before.distanceToSqr(after)>4) return false;
        int x=exit.getX()-gate.getX(), z=exit.getZ()-gate.getZ();
        if (x*dx+z*dz!=0 || Math.abs(x*dz-z*dx)>WIDTH) return false;
        Vec3 feet=Vec3.atBottomCenterOf(exit);
        double a=(before.x-feet.x)*dx+(before.z-feet.z)*dz;
        double b=(after.x-feet.x)*dx+(after.z-feet.z)*dz;
        return a<0 && b>=0 && b-a>=.025 && after.distanceToSqr(feet)<=.5*.5
                && live.path(before,after,feet).check()==Check.OK;
    }
}
