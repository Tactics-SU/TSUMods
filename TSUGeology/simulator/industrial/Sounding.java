package tsu.geology.sim;

import tsu.geology.sim.Industrial.*;
import java.io.*;
import java.util.*;
import static java.lang.Math.*;

/** Plan + synthetic height samples only. No chunk generation for the station. */
final class Sounding {
    static final String[] METHODS={"MAG","EM","GR","ANY"};
    final Industrial world;
    final Map<String,double[]> rocks=new HashMap<>();
    record Cell(int x,int z,int[] values){}
    record Source(Lens lens,double depth,double variance,double[] strength){
        double contribution(int x,int z,int m){
            int a=x-lens.d.x(),b=z-lens.d.z();double q=(a*a+b*b)/variance;
            return q<12?strength[m]*exp(-.5*q):0;
        }
    }
    final List<Source> sources=new ArrayList<>();
    // Synthetic topography is known analytically, not sampled from distant Minecraft chunks.
    record Mass(double volume,double depth){}
    static Mass mass(Lens l){
        int a=l.anchor();double sum=0,moment=0;
        for(int i=0;i<12;i++)for(int j=0;j<12;j++){
            int u=(2*i+1)*l.rx/12-l.rx,v=(2*j+1)*l.rz/12-l.rz;
            var c=Scene.terrain(l.d.x()+u,l.d.z()+v,l.seed);var b=l.shape(u,v,c,a);
            double n=l.expected(b,c);sum+=n;moment+=n*(c.surface()-.5*(b.top()+b.bottom()));
        }
        return new Mass(sum*l.rx*l.rz/36,sum==0?0:moment/sum);
    }
    static double variance(double width,double depth){return width*width+.64*depth*depth;}
    static double peak(double width,double depth){return width*width/variance(width,depth)/(1+depth/32);}
    final List<Cell> sheet=new ArrayList<>();
    Sounding(Industrial w)throws IOException{
        world=w;
        Properties props=new Properties();
        for(String file:List.of("exploration","industrial/contrasts"))try(var in=Industrial.read(file)){props.load(in);}
        for(String id:props.stringPropertyNames()){
            var v=Arrays.stream(props.getProperty(id).split(",")).mapToDouble(Double::parseDouble).toArray();
            if(v.length!=3||Arrays.stream(v).anyMatch(a->!Double.isFinite(a)))throw new IOException(id);
            rocks.put(id,v);
        }

        for(var l:w.bodies){var d=l.d;var f=d.family();var mix=f.ores();
            if(abs(d.x()-w.plan.sx)>2304||abs(d.z()-w.plan.sz)>2304)continue;
            double[] v=new double[3];double width=.48*128+.22*max(f.width(),f.length());
            boolean physical=w.mode.horizons()&&l.plane;
            var mass=physical?mass(l):new Mass(l.estimate(),f.cover());
            double n=physical?mass.volume*peak(width,mass.depth):mass.volume/(1+f.cover()/32.0);
            for(int i=0;i<mix.ids().size();i++)for(int m=0;m<3;m++)v[m]+=n*mix.values().get(i)*rocks.get(mix.ids().get(i))[m]/mix.total();
            sources.add(new Source(l,mass.depth,physical?variance(width,mass.depth):width*width,v));
        }
        for(int dz=-1472;dz<=1472;dz+=128)for(int dx=-1472;dx<=1472;dx+=128){
            if(dx*dx+dz*dz>1536*1536)continue;
            int x=w.plan.sx+dx,z=w.plan.sz+dz;double[] sum=new double[3];
            for(var s:sources)for(int m=0;m<3;m++)sum[m]+=s.contribution(x,z,m);
            int[] values=new int[3];for(int m=0;m<3;m++)values[m]=(int)round(100*tanh(sum[m]/42000));
            sheet.add(new Cell(x,z,values));
        }
    }
    static int best(int[] v){int m=0;for(int i=1;i<3;i++)if(abs(v[i])>abs(v[m]))m=i;return m;}
    record Reading(int[] values,double[] east,double[] south){
        int power(){return abs(values[best(values)]);}
        String direction(int m){
            if(values[m]==0||hypot(east[m],south[m])<1e-6)return "—";
            int sign=Integer.signum(values[m]);
            return new String[]{"В","ЮВ","Ю","ЮЗ","З","СЗ","С","СВ"}[floorMod(round(atan2(sign*south[m],sign*east[m])*4/PI),8)];
        }
    }
    static final class Meter {
        final double[] sum=new double[3],east=new double[3],south=new double[3];
        void add(int x,int y,int z,double[] rock){
            int d=x*x+y*y+z*z;if(d>=1024)return;
            double t=1-sqrt(d)/32;
            for(int i=0;i<3;i++){double v=rock[i]*t*t;sum[i]+=v;east[i]+=x*v;south[i]+=z*v;}
        }
        Reading read(){int[] values=new int[3];for(int i=0;i<3;i++)values[i]=(int)round(100*sum[i]/(abs(sum[i])+160));return new Reading(values,east,south);}
    }
    // Depth is a virtual measurement level, not a second ore source or permanent excavation.
    Reading measure(int x,int z,int depth){
        int y=world.surface(x,z)+1-depth;var meter=new Meter();
        for(int i=(x-31)>>4;i<=(x+31)>>4;i++)for(int j=(z-31)>>4;j<=(z+31)>>4;j++)
            for(var b:world.chunk(i,j))meter.add(b.x()-x,b.y()-y,b.z()-z,rocks.get(b.id()));
        return meter.read();
    }
    Map<String,Integer> hammer(int x,int z,int depth){
        int y=world.surface(x,z)-depth;Map<String,Integer> counts=new TreeMap<>();
        for(int i=(x-10)>>4;i<=(x+10)>>4;i++)for(int j=(z-10)>>4;j<=(z+10)>>4;j++)
            for(var b:world.chunk(i,j))if(abs(b.x()-x)<=10&&abs(b.z()-z)<=10&&abs(b.y()-y)<=10)counts.merge(b.id(),1,Integer::sum);
        return counts;
    }
    static String probe(Map<String,Integer> counts){
        if(counts.isEmpty())return "нет признаков";
        var text=new StringJoiner(", ");counts.forEach((id,n)->text.add(id+": "+(n<5?"следы":n<40?"мало":n<200?"заметно":"много")));return text.toString();
    }
}
