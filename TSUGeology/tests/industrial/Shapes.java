package tsu.geology.sim;

import tsu.geology.*;
import java.util.*;
import static tsu.geology.sim.Industrial.*;

public final class Shapes {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Locale.setDefault(Locale.ROOT);
        var baseline=new Industrial(42,"standard",Mode.CONTROL,0,0);
        for(var mode:Mode.values()){
            var w=new Industrial(42,"standard",mode,0,0);
            check(w.plan.starters.equals(baseline.plan.starters));
            var seen=new HashSet<String>();
            var ordered=new ArrayList<>(w.bodies);ordered.sort(Comparator.comparingDouble(l->Math.hypot(l.d.x(),l.d.z())));
            for(var l:ordered){var d=l.d;var f=d.family();if(Starter.is(d)||!seen.add(f.name()))continue;
                var s=w.stats(l);check(s.total()>0&&s.total()<=s.eligible());
                System.out.printf("%s %s %d,%d %dx%d %.1f%% cover=%d..%d out=%d %s bands=%s/%s ref=%.0f%n",mode.name(),f.name(),d.x(),d.z(),2*l.rx,2*l.rz,s.fill(),s.minCover(),s.maxCover(),s.exposed(),Arrays.toString(s.ores()),Arrays.toString(s.filledBands()),Arrays.toString(s.eligibleBands()),l.estimate());
                if(l.constant)check(Math.abs(s.fill()-f.density())<2);
                if(l.plane){
                    var hill=new Scene.Ground(88,-62,0,0);var ravine=new Scene.Ground(42,-62,0,0);
                    var b=l.shape(0,0,hill,64);check(b.top()==l.roof(64));
                    check(l.shape(0,0,ravine,64).top()<=42);
                }
            }
            check(seen.size()==(mode==Mode.CONTROL?3:4));
        }
        for(var mode:List.of(Mode.PLANE,Mode.DEEP)) reverse(mode);
    }
    static void reverse(Mode mode)throws Exception{
        var big=new Industrial(-1,"rail",mode,-96,32);
        var l=big.bodies.stream().filter(a->a.d.x()<0&&a.d.z()<0).max(Comparator.comparingInt(a->a.rx)).orElseThrow();
        check(l.rx>96);
        var d=l.d;var coords=new ArrayList<int[]>();
        for(int x=(d.x()-l.rx-1)>>4;x<=(d.x()+l.rx)>>4;x++)for(int z=(d.z()-l.rz-1)>>4;z<=(d.z()+l.rz)>>4;z++)coords.add(new int[]{x,z});
        var hashes=new HashMap<Long,Integer>();
        for(int pass=0;pass<2;pass++){
            big.cache.clear();int count=0;
            for(int[] p:coords){var blocks=big.chunk(p[0],p[1]);long key=((long)p[0]<<32)^(p[1]&0xffffffffL);
                if(pass==0)hashes.put(key,blocks.hashCode());else check(hashes.get(key)==blocks.hashCode());
                var unique=new BitSet();
                for(var b:blocks){check(b.x()>>4==p[0]&&b.z()>>4==p[1]);
                    int k=(b.y()-Scene.LOW)*256+(b.z()&15)*16+(b.x()&15);check(!unique.get(k));unique.set(k);
                    check(Scene.terrain(b.x(),b.z(),big.seed).replaceable(b.y()));if(b.owner()==l)count++;
                }
            }
            check(count==big.stats(l).total()&&count>0);Collections.reverse(coords);
        }
        System.out.println("Reversed negative chunks="+coords.size()+" width="+2*l.rx+" PASS");
    }
}
