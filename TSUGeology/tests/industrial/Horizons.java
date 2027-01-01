package tsu.geology.sim;
import java.util.*;
import tsu.geology.*;
import static tsu.geology.sim.Industrial.*;
import static tsu.geology.sim.Shapes.check;
import static java.lang.Math.*;

public class Horizons {
    public static void main(String[] args)throws Exception{
        for(var mode:List.of(Mode.LEVELS,Mode.DEEP))for(var name:Control.MODES){
            var groups=new TreeMap<String,Integer>();var floors=new IntSummaryStatistics();int columns=0;
            for(int seed=42;seed<46;seed++){
                var w=new Industrial(seed,name,mode,-96,32);
                var original=new Industrial(seed,name,Mode.PLANE,-96,32);
                record Id(long seed,int x,int z){}
                var old=new HashMap<Id,Lens>();for(var l:original.bodies)old.put(new Id(l.d.seed(),l.d.x(),l.d.z()),l);
                check(w.plan.starters.equals(original.plan.starters));
                if(mode==Mode.LEVELS)check(w.bodies.size()==original.bodies.size());
                for(var l:w.bodies){var d=l.d;var f=d.family();var ref=old.get(new Id(d.seed(),d.x(),d.z()));
                    check(ref!=null&&ref.d.x()==d.x()&&ref.d.z()==d.z());
                    if(Starter.is(d)||mode==Mode.LEVELS)check(d.equals(ref.d));
                    if(Starter.is(d)){check(!l.constant&&!l.plane);continue;}
                    check(l.horizon==Horizon.draw(d));int a=l.anchor();
                    var c=l.raw(0,0,a);check(c.top()-c.bottom()+1==f.thickness());
                    if(l.horizon==Horizon.ZERO)check(abs(c.top()+c.bottom())<=11);
                    if(l.horizon==Horizon.BED)check(c.bottom()<-30);
                    var key=f.name()+l.horizon;
                    if(groups.merge(key,1,Integer::sum)==1){var s=w.stats(l);check(s.total()>0&&abs(s.fill()-f.density())<2);}
                    if(l.horizon==Horizon.SHALLOW){
                        if(mode==Mode.LEVELS)check(l.shape(1,2,REF,64).equals(ref.shape(1,2,REF,64)));
                        continue;
                    }
                    int bottom=100;
                    for(int u=-l.rx;u<l.rx;u++)for(int v=-l.rz;v<l.rz;v++){
                        var b=l.raw(u,v,a);if(b.bottom()>b.top())continue;
                        columns++;bottom=min(bottom,b.bottom());check(b.bottom()>=REF.floor());
                        check(l.shape(u,v,REF,88).bottom()==b.bottom());
                        var flat=l.geo.body(u,v,Lens.UNCUT);check(b.top()-b.bottom()==flat.top()-flat.bottom());
                    }
                    if(l.horizon==Horizon.BED)floors.accept(bottom);
                }
            }
            check(groups.size()==12&&floors.getMin()>=-60&&floors.getMax()<=-46);
            System.out.printf("%s %s groups=%d protected columns=%d deepest Y=%d..%d%n",mode.name(),name,groups.size(),columns,floors.getMin(),floors.getMax());
        }
    }
}
