package tsu.geology.sim;
import java.util.*;
import tsu.geology.Starter;
import static tsu.geology.sim.Shapes.check;
import static tsu.geology.sim.Sounding.*;
public class Channels {
    public static void main(String[] args)throws Exception{
        var meter=new Meter();var v=new double[]{1,1,-1};
        for(int i=0;i<10000;i++)meter.add(0,-32,0,v);
        check(meter.read().power()==0);meter.add(0,-31,0,v);check(meter.sum[0]>0);
        check(best(new int[]{10,10,-10})==0&&best(new int[]{0,2,-3})==2);
        var counts=new TreeMap<String,int[]>();
        for(int seed=42;seed<62;seed++){
            var w=new Industrial(seed,"standard",Industrial.Mode.PLANE,0,0);var s=new Sounding(w);
            check(s.sheet.size()==448&&w.cache.isEmpty());
            var seen=new HashSet<String>();
            var ordered=new ArrayList<>(w.bodies);ordered.sort(Comparator.comparingDouble(l->Math.hypot(l.d.x(),l.d.z())));
            for(var l:ordered){var d=l.d;var name=d.family().name();if(Starter.is(d)||!seen.add(name))continue;
                var r=s.measure(d.x(),d.z(),0);var a=counts.computeIfAbsent(name,k->new int[7]);
                a[r.power()==0?3:best(r.values())]++;if(r.power()>=10)a[4]++;
                if(!s.hammer(d.x(),d.z(),0).isEmpty())a[5]++;
                if(!s.hammer(d.x(),d.z(),16).isEmpty())a[6]++;
                if(seed==42)System.out.println(name+" "+Arrays.toString(r.values())+" "+r.direction(best(r.values())));
            }
        }
        counts.forEach((k,a)->System.out.println(k+" MAG EM GR zero >=10 H0 H16 "+Arrays.toString(a)));
    }
}
