package tsu.geology.sim;

import tsu.geology.*;
import tsu.geology.Region.Deposit;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static java.lang.Math.*;

/** Synthetic world. Regional estimates and block samples deliberately take different paths. */
final class Prospecting {
    enum Method {
        MAG("Магнитное поле"), EM("Проводимость"), GRAV("Плотность");
        final String label;
        Method(String label){this.label=label;}
        public String toString(){return label;}
    }
    record Source(Deposit body,double[] contrast){}
    record Block(int x,int y,int z,String ore){}
    record Reading(double strength,double east,double south){}
    final long seed;
    final List<Source> sources=new ArrayList<>();
    final Map<String,double[]> rocks=new TreeMap<>();
    final List<Deposit> quarries=new ArrayList<>();
    int signature(){
        int h=1;
        for(var e:rocks.entrySet())h=31*h+e.getKey().hashCode()+Arrays.hashCode(e.getValue());
        return h;
    }
    final Map<Long,List<Block>> cache=new LinkedHashMap<>(128,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<Long,List<Block>> e){return size()>192;}
    };
    static final int LIMIT=8192;
    Prospecting(long seed,Path properties) throws IOException {
        this.seed=seed;
        var props=new Properties();
        try(var in=Prospecting.class.getResourceAsStream("/profiles/exploration.properties")){props.load(in);}
        if(properties!=null && Files.exists(properties))try(var in=Files.newBufferedReader(properties)){props.load(in);}
        for(String id:props.stringPropertyNames()){
            double[] v=Arrays.stream(props.getProperty(id).split(",")).mapToDouble(Double::parseDouble).toArray();
            if(v.length!=3 || Arrays.stream(v).anyMatch(a->!Double.isFinite(a)||abs(a)>10))throw new IOException("Контрасты: "+id);
            rocks.put(id,v);
        }
        var plan=new WorldPlan(Regional.load("@playable"),seed,Supply.Settings.load("@playable").presets().getFirst(),0,0,(x,z)->true);
        int edge=LIMIT+WorldPlan.MAX_SIDE;
        for(var d:plan.query(-edge,-edge,edge,edge)){
            if(Starter.quarry(d))quarries.add(d);
            var f=Supply.survey(d,seed);
            double[] contrast=new double[3];
            for(String id:d.family().ores().ids())for(int i=0;i<3;i++)
                contrast[i]+=rocks.get(id)[i]*f.amount(id)/(1+d.family().cover()/32.0);
            sources.add(new Source(d,contrast));
        }
    }
    // Smooth signed contrasts, not physical units. Width also includes the survey footprint.
    double forecast(int method,double x,double z,int cell){
        double sum=0;
        for(var s:sources){
            var d=s.body; double dx=x-d.x(), dz=z-d.z();
            double spread=.48*cell+.22*max(d.family().width(),d.family().length());
            double q=(dx*dx+dz*dz)/(spread*spread);
            if(q<12)sum+=s.contrast[method]*exp(-.5*q);
        }
        return tanh(sum/42000);
    }
    int surface(int x,int z){
        int cut=0;
        for(var d:quarries)if(abs(x-d.x())<=10&&abs(z-d.z())<=10)cut=max(cut,Starter.cut(x-d.x(),z-d.z(),d.seed()));
        return Scene.terrain(x,z,seed).surface()-cut;
    }
    List<Block> chunk(int cx,int cz){
        long key=((long)cx<<32)^(cz&0xffffffffL);
        var found=cache.get(key);if(found!=null)return found;
        var blocks=new ArrayList<Block>();var used=new BitSet();
        int[] heights=new int[256];Arrays.fill(heights,Integer.MIN_VALUE);
        for(var s:sources){
            var d=s.body;
            d.generate(cx,cz,(x,z)->Scene.terrain(x,z,seed),(x,y,z,i)->{
                int p=(z&15)*16+(x&15),k=(y-Scene.LOW)*256+p;
                if(heights[p]==Integer.MIN_VALUE)heights[p]=surface(x,z);
                if(y<=heights[p]&&!used.get(k)){
                    used.set(k);blocks.add(new Block(x,y,z,d.family().ores().ids().get(i)));
                }
            });
        }
        cache.put(key,blocks);return blocks;
    }
    List<Block> nearby(int x,int z,int r){
        var result=new ArrayList<Block>();
        for(int i=(x-r)>>4;i<=(x+r)>>4;i++)for(int j=(z-r)>>4;j<=(z+r)>>4;j++)result.addAll(chunk(i,j));
        return result;
    }
    Reading measure(int m,int x,int y,int z,int r){
        double sum=0,e=0,s=0;
        for(var b:nearby(x,z,r)){
            int dx=b.x-x,dz=b.z-z,dy=b.y-y;
            double t=1-sqrt(dx*dx+dz*dz+dy*dy)/r;
            if(t<=0)continue;
            double w=rocks.get(b.ore)[m]*t*t;
            sum+=w;e+=w*dx;s+=w*dz;
        }
        return new Reading(sum/(abs(sum)+160),e*signum(sum),s*signum(sum));
    }
    Map<String,Integer> hammer(int x,int y,int z){
        var counts=new TreeMap<String,Integer>();
        for(var b:nearby(x,z,8))if(abs(x-b.x)<=8&&abs(z-b.z)<=8&&abs(y-b.y)<=8)counts.merge(b.ore,1,Integer::sum);
        return counts;
    }
}
