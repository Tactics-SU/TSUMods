package tsu.geology.sim;
import java.util.*;
import static tsu.geology.sim.Industrial.*;
import static tsu.geology.sim.Shapes.check;
import static java.lang.Math.*;

public class DepthSignal {
    public static void main(String[] args)throws Exception{
        Locale.setDefault(Locale.ROOT);
        for(int depth:new int[]{16,64,112}){
            double var=Sounding.variance(90,depth),peak=Sounding.peak(90,depth);
            check(peak<Sounding.peak(90,depth-1)&&var>Sounding.variance(90,depth-1));
            System.out.printf("equal mass depth=%d sigma=%.1f peak=%.3f relative128=%.3f%n",depth,sqrt(var),peak,exp(-8192/var));
        }
        var meter=new Sounding.Meter();double[] v={100000,100000,100000};
        meter.add(0,32,0,v);check(meter.read().power()==0);meter.add(0,31,0,v);check(meter.read().power()>0);
        var n=new int[3];var local=new int[3];var probe=new int[3];var depth=new double[3];var off=new double[3];
        for(int seed=42;seed<62;seed++){
            var w=new Industrial(seed,"standard",Mode.DEEP,0,0);var s=new Sounding(w);
            check(w.cache.isEmpty()&&s.sheet.size()==448);
            var seen=new HashSet<Horizon>();
            for(var src:s.sources){var l=src.lens();var d=l.d;
                if(!l.plane||!seen.add(l.horizon))continue;
                int k=l.horizon.ordinal();n[k]++;depth[k]+=src.depth();
                // Independent direct depth of all generated blocks of this owner.
                long count=0,total=0;var only=new Sounding.Meter();boolean hit=false;
                int y=w.surface(d.x(),d.z());
                for(int cx=(d.x()-l.rx)>>4;cx<=(d.x()+l.rx-1)>>4;cx++)for(int cz=(d.z()-l.rz)>>4;cz<=(d.z()+l.rz-1)>>4;cz++){
                    for(var b:w.chunk(cx,cz))if(b.owner()==l){count++;total+=w.surface(b.x(),b.z())-b.y();
                        int dx=b.x()-d.x(),dz=b.z()-d.z();only.add(dx,b.y()-y-1,dz,s.rocks.get(b.id()));
                        if(abs(dx)<=10&&abs(dz)<=10&&abs(y-b.y())<=10)hit=true;
                    }
                }
                check(count>0);off[k]+=abs(src.depth()-(double)total/count);
                if(only.read().power()>0)local[k]++;if(hit)probe[k]++;
            }
        }
        for(var h:Horizon.values()){int i=h.ordinal();check(n[i]>0&&off[i]/n[i]<2);
            System.out.printf("%s n=%d depth=%.1f mean absolute error=%.2f GP=%d hammer=%d%n",h.name(),n[i],depth[i]/n[i],off[i]/n[i],local[i],probe[i]);}
        check(local[0]>0&&local[2]==0&&probe[2]==0);
    }
}
