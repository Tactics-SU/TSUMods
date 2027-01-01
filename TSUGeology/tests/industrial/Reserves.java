package tsu.geology.sim;
import java.util.*;
import tsu.geology.*;
import static tsu.geology.sim.Industrial.*;
import static java.lang.Math.*;

/** Gross expected blocks by component, not an extraction or processing model. */
public class Reserves {
    static class Stock {
        final double[] sum=new double[1000],first=new double[1000],second=new double[1000];
        int n;
        void add(int i,double amount){sum[i]+=amount;if(n==0)first[i]=amount;else if(n==1)second[i]=amount;n++;}
        void report(String id){
            Arrays.sort(first);Arrays.sort(second);Arrays.sort(sum);
            System.out.printf("%s R3072 mean=%.0f median=%.0f first=%.0f second=%.0f%n",id,Arrays.stream(sum).average().orElseThrow(),sum[499],first[499],second[499]);
        }
    }
    public static void main(String[] args)throws Exception{
        Locale.setDefault(Locale.ROOT);
        var modes=args.length==0?List.of(Mode.CONTROL,Mode.PLANE):List.of(Mode.LEVELS,Mode.DEEP);
        for(var mode:modes)for(String name:Control.MODES){
            var cfg=config(mode);var p=preset(name);var stock=new TreeMap<String,Stock>();long start=System.nanoTime();int total=0;
            for(int i=0;i<1000;i++){
                var plan=new WorldPlan(cfg,42+i,p,0,0,(x,z)->true);
                var bodies=plan.query(-3072,-3072,3073,3073);
                bodies.removeIf(d->Starter.is(d)||d.x()*d.x()+d.z()*d.z()>3072*3072);
                bodies.sort(Comparator.comparingInt(d->d.x()*d.x()+d.z()*d.z()));
                total+=bodies.size();for(var s:stock.values())s.n=0;
                for(var d:bodies){var mix=d.family().ores();double count=new Lens(d,42+i,mode).estimate();
                    for(int j=0;j<mix.ids().size();j++)stock.computeIfAbsent(mix.ids().get(j),k->new Stock()).add(i,count*mix.values().get(j)/mix.total());}
            }
            System.out.printf("%s %s industrial=%d %.3fs%n",mode.name(),name,total,(System.nanoTime()-start)*1e-9);stock.forEach((id,s)->s.report(id));
            long raw=0,eroded=0,open=0;int shallow=0;double worst=0;
            var errors=new TreeMap<String,DoubleSummaryStatistics>();var actual=new TreeMap<String,DoubleSummaryStatistics>();
            for(int seed=42;seed<52;seed++){
                var w=new Industrial(seed,name,mode,0,0);var seen=new HashSet<String>();
                var ordered=new ArrayList<>(w.bodies);ordered.sort(Comparator.comparingDouble(l->hypot(l.d.x(),l.d.z())));
                for(var l:ordered){var d=l.d;var f=d.family();if(Starter.is(d)||!seen.add(f.name()))continue;
                    double sum=0;for(int u=-l.rx;u<l.rx;u++)for(int v=-l.rz;v<l.rz;v++)sum+=l.expected(l.shape(u,v,REF,64),REF);
                    double est=l.estimate();var stats=w.stats(l);int count=stats.total();
                    if(mode.horizons()&&f.ores().ids().contains("Coal")&&l.horizon==Horizon.SHALLOW){
                        int gross=0,lost=0,a=l.anchor();
                        for(int u=-l.rx;u<l.rx;u++)for(int v=-l.rz;v<l.rz;v++){
                            var b=l.raw(u,v,a);int n=max(0,b.top()-b.bottom()+1);gross+=n;
                            lost+=clamp(b.top()-Scene.terrain(d.x()+u,d.z()+v,seed).surface(),0,n);
                        }
                        raw+=gross;eroded+=lost;open+=stats.exposed();shallow++;worst=max(worst,100.0*lost/gross);
                    }
                    errors.computeIfAbsent(f.name(),k->new DoubleSummaryStatistics()).accept(100*abs(est-sum)/sum);
                    actual.computeIfAbsent(f.name(),k->new DoubleSummaryStatistics()).accept(100*abs(est-count)/max(1,count));
                }
            }
            if(raw>0)System.out.printf("shallow coal n=%d erosion=%d/%d (%.2f%%), worst=%.2f%% exposed=%d%n",shallow,eroded,raw,100.0*eroded/raw,worst,open);
            errors.forEach((k,v)->System.out.printf("%s n=%d grid mean/max=%.2f/%.2f terrain=%.2f/%.2f%%%n",k,v.getCount(),v.getAverage(),v.getMax(),actual.get(k).getAverage(),actual.get(k).getMax()));
        }
    }
}
