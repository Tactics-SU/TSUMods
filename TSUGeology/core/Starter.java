package tsu.geology;

import java.util.*;
import java.util.function.BiPredicate;
import static tsu.geology.Region.*;
import static tsu.geology.RegionConfig.*;

/** A compact supply district. The central open cut is independent of the ore shape. */
public record Starter(int radius,int count,int size,int thickness,int density,int step,int chance,int primaryWeight,int secondaryWeight) {
    public Starter {
        if(radius<100||radius>150||count<4||count>8||size<22||size>32||thickness<10||thickness>32
                ||primaryWeight<1||primaryWeight>100000||secondaryWeight<1||secondaryWeight>100000
                ||density<1||density>100||step<1024||step>8192||chance<0||chance>100)
            throw new IllegalArgumentException("Invalid starter district");
    }
    public static Starter read(Properties p) {
        return new Starter(Integer.parseInt(p.getProperty("starter.radius","128")),Integer.parseInt(p.getProperty("starter.count","6")),
            Integer.parseInt(p.getProperty("starter.size","28")),Integer.parseInt(p.getProperty("starter.thickness","18")),
            Integer.parseInt(p.getProperty("starter.density","55")),Integer.parseInt(p.getProperty("starter.spacing","2048")),
            Integer.parseInt(p.getProperty("starter.chance","0")),
            Integer.parseInt(p.getProperty("starter.primaryWeight","60")),Integer.parseInt(p.getProperty("starter.secondaryWeight","20")));
    }
    private static final Weights TYPES=new Weights(List.of("starter"),List.of(1),1);
    private static final Province TYPE=new Province("Старт",0x356054,TYPES);
    public static boolean is(Deposit d){return d.area().site().type()==TYPE;}
    public static boolean quarry(Deposit d){return is(d)&&d.x()==d.area().x()&&d.z()==d.area().z();}
    public static int cut(int u,int v,long seed) {
        double edge=Math.hypot(u,v)+0.7*Math.sin(u*0.68+v*0.49+(seed&31));
        int depth=edge<4?6:edge<7?4:edge<10?2:0;
        if(u>=0&&Math.abs(v)<=2)depth=Math.min(6,Math.max(0,9-u));
        return depth;
    }
    public List<Deposit> at(long seed,List<String> ids,int x,int z,BiPredicate<Integer,Integer> dry) {
        var rng=new SplittableRandom(seed);
        var area=new Area(x,z,new Site(x,z,TYPE),new District("Старт",100,radius,count,TYPES));
        var out=new ArrayList<Deposit>();double phase=rng.nextDouble(2*Math.PI);
        for(int i=0;i<count;i++) {
            String id=ids.get(i%ids.size());
            var components=new ArrayList<>(ids);
            components.remove(id);components.addFirst(id);
            var weights=new ArrayList<>(Collections.nCopies(ids.size(),secondaryWeight));
            weights.set(0,primaryWeight);
            var ore=new Weights(List.copyOf(components),List.copyOf(weights),primaryWeight+(ids.size()-1)*secondaryWeight);
            var f=new Family("Старт · "+id,0xffeca3,Kind.surface,size,size,0,thickness,density,ore);
            int px=x,pz=z;
            if(i!=0)for(int t=0;t<4;t++) {
                double angle=phase+2*Math.PI*(i-1+rng.nextDouble(-0.06,0.06))/(count-1);
                int r=radius-24-rng.nextInt(10);
                px=x+(int)Math.round(Math.cos(angle)*r);pz=z+(int)Math.round(Math.sin(angle)*r);
                if(dry.test(px,pz))break;
            }
            out.add(new Deposit(px,pz,area,f,rng.nextLong()));
        }
        return List.copyOf(out);
    }
    public List<Deposit> nearby(long seed,WorldPlan.Rules rules,int sx,int sz,int x,int z,int ex,int ez) {
        if(chance==0)return List.of();
        List<Deposit> out=new ArrayList<>();
        for(int a=Math.floorDiv(x-radius,step);a<=Math.floorDiv(ex+radius,step);a++)
            for(int b=Math.floorDiv(z-radius,step);b<=Math.floorDiv(ez+radius,step);b++) {
                var rng=new SplittableRandom(seed^a*0x9e3779b97f4a7c15L^b*0xd1b54a32d192ed03L);
                if(rng.nextInt(100)>=chance)continue;
                int px=a*step+rng.nextInt(step/4,step*3/4),pz=b*step+rng.nextInt(step/4,step*3/4);
                if(Math.hypot(px-sx,pz-sz)<rules.radius()+radius||px+radius<x||px-radius>=ex||pz+radius<z||pz-radius>=ez)continue;
                for(var d:at(rng.nextLong(),rules.ores(),px,pz,(u,v)->true))
                    if(d.x()>=x&&d.x()<ex&&d.z()>=z&&d.z()<ez)out.add(d);
            }
        return out;
    }
}
