package tsu.geology.sim;

import tsu.geology.*;
import java.util.*;
import static tsu.geology.sim.Industrial.*;
import static java.lang.Math.*;

/** R3072, centres only. Accessible vertical bands are not a prediction of blind discovery. */
public class Access {
    static final int R=3072;
    static final int[] LIMIT={10,42,Scene.HEIGHT};
    static final class Series {
        final double[] sum=new double[1000],first=new double[1000],second=new double[1000];
        final int[] a=new int[1000],b=new int[1000];
        Series(){Arrays.fill(a,Control.MISS);Arrays.fill(b,Control.MISS);}
        void add(int i,int r2,double n){
            if(n<=0)return;
            if(a[i]==Control.MISS){a[i]=r2;first[i]=n;}
            else if(b[i]==Control.MISS){b[i]=r2;second[i]=n;}
            sum[i]+=n;
        }
        void report(String id){
            Arrays.sort(first);Arrays.sort(second);Arrays.sort(a);Arrays.sort(b);
            System.out.printf("%s mean=%.0f median1/2=%.0f/%.0f R1536=%d/%d missing=%d/%d first=%d/%d second=%d/%d%n",id,Arrays.stream(sum).average().orElseThrow(),first[499],second[499],Control.Distances.count(a,1536),Control.Distances.count(b,1536),1000-Control.Distances.count(a,R),1000-Control.Distances.count(b,R),Control.Distances.q(a,500),Control.Distances.q(a,900),Control.Distances.q(b,500),Control.Distances.q(b,900));
        }
    }
    static double[] sample(Lens l){
        double[] n=new double[LIMIT.length];int anchor=l.anchor();
        for(int i=0;i<12;i++)for(int j=0;j<12;j++){
            int u=(2*i+1)*l.rx/12-l.rx,v=(2*j+1)*l.rz/12-l.rz;
            var c=Scene.terrain(l.d.x()+u,l.d.z()+v,l.seed);var b=l.shape(u,v,c,anchor);
            for(int k=0;k<n.length;k++){
                int low=max(b.bottom(),c.surface()-LIMIT[k]);
                int count=max(0,b.top()-low+1);
                if(c.radius2()>0)for(int y=low;y<=b.top();y++)if(!c.replaceable(y))count--;
                n[k]+=count;
            }
        }
        for(int k=0;k<n.length;k++)n[k]*=l.rx*l.rz/36.0*l.d.family().density()/100;
        Shapes.check(n[0]<=n[1]&&n[1]<=n[2]);return n;
    }
    public static void main(String[] args)throws Exception{
        Locale.setDefault(Locale.ROOT);
        for(var mode:List.of(Mode.PLANE,Mode.LEVELS,Mode.DEEP))for(var name:Control.MODES){
            var cfg=config(mode);var p=preset(name);var stats=new TreeMap<String,Series>();
            var count=new TreeMap<String,int[]>();var amounts=new TreeMap<String,double[]>();long start=System.nanoTime();
            for(int i=0;i<1000;i++){
                var plan=new WorldPlan(cfg,42+i,p,0,0,(x,z)->true);
                var bodies=plan.query(-R,-R,R+1,R+1);
                bodies.removeIf(d->Starter.is(d)||d.x()*d.x()+d.z()*d.z()>R*R);
                bodies.sort(Comparator.comparingInt(d->d.x()*d.x()+d.z()*d.z()));
                for(var d:bodies){
                    var l=new Lens(d,42+i,mode);var n=sample(l);int h=l.horizon.ordinal(),r2=d.x()*d.x()+d.z()*d.z();
                    count.computeIfAbsent(d.family().name(),k->new int[3])[h]++;
                    count.computeIfAbsent("*",k->new int[3])[h]++;
                    var mix=d.family().ores();
                    for(int j=-1;j<mix.ids().size();j++){
                        String id=j<0?"*":mix.ids().get(j);double part=j<0?1:(double)mix.values().get(j)/mix.total();
                        amounts.computeIfAbsent(id,k->new double[3])[h]+=n[2]*part/1000;
                        for(int k=0;k<n.length;k++)stats.computeIfAbsent(id+"/"+LIMIT[k],key->new Series()).add(i,r2,n[k]*part);
                    }
                }
            }
            System.out.printf("%s %s %.3fs%n",mode.name(),name,(System.nanoTime()-start)*1e-9);
            count.forEach((key,v)->System.out.println(key+" bodies="+Arrays.toString(v)));
            amounts.forEach((key,v)->System.out.printf("%s mass=%.0f/%.0f/%.0f%n",key,v[0],v[1],v[2]));
            stats.forEach((key,v)->v.report(key));
        }
    }
}
