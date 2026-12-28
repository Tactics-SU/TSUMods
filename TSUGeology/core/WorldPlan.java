package tsu.geology;

import java.util.*;
import java.util.function.BiPredicate;
import static tsu.geology.Region.*;
import static tsu.geology.RegionConfig.*;

/** Only immutable world inputs; querying a rectangle never moves the starting deposits. */
public final class WorldPlan {
    public static final int MAX_SIDE=576;
    public record Rules(int radius,List<String> ores,int min,int max,boolean scaling,int start,int step,double cap,Starter starter) {
        public Rules {
            if(radius<0 || min<20 || max<min || max>8192 || radius>0 && max+starter.radius()>radius || ores.size()>starter.count() || ores.isEmpty()
                || ores.size()>8 || new HashSet<>(ores).size()!=ores.size() || start<0 || step<1 || !(cap>=1 && cap<=16))
                throw new IllegalArgumentException("Invalid spawn or distance settings");
        }
        public static Rules read(Properties p) {
            return new Rules(Boolean.parseBoolean(p.getProperty("spawn.enabled","false"))?Integer.parseInt(p.getProperty("spawn.radius")):0,
                List.of(p.getProperty("spawn.guaranteed","Fe,Cu,Coal").split("\\s*,\\s*")),
                Integer.parseInt(p.getProperty("spawn.minDistance","96")),Integer.parseInt(p.getProperty("spawn.maxDistance","512")),
                Boolean.parseBoolean(p.getProperty("distanceScaling.enabled","false")),Integer.parseInt(p.getProperty("distanceScaling.start","768")),
                Integer.parseInt(p.getProperty("distanceScaling.doubleEvery","4000")),Double.parseDouble(p.getProperty("distanceScaling.maxMultiplier","8")),Starter.read(p));
        }
        public double multiplier(double distance){return scaling?Math.min(cap,1+Math.max(0,distance-start)/step):1;}
    }
    public record Preset(String name,int keep,double scale,Rules rules) {
        public Preset {
            if(keep<1 || keep>100 || !(scale>=1 && scale<=4))throw new IllegalArgumentException(name);
        }
        public static Preset read(Properties p,String id,String name) {
            return new Preset(name,Integer.parseInt(p.getProperty(id+".keep")),Double.parseDouble(p.getProperty(id+".scale")),Rules.read(p));
        }
        public Deposit apply(Deposit p,long seed,int sx,int sz) {
            double distance=Math.hypot(p.x()-sx,p.z()-sz);
            Family f=p.family();
            if(f.kind()!=Kind.surface) {
                long key=seed+0x9e3779b97f4a7c15L*p.area().x()+0xd1b54a32d192ed03L*p.area().z();
                if(keep<100 && new SplittableRandom(key).nextInt(100)>=keep)return null;
                double factor=scale*StrictMath.sqrt(rules.multiplier(distance));
                int w=Math.min(MAX_SIDE,(int)Math.round(f.width()*factor));
                int h=Math.min(MAX_SIDE,(int)Math.round(f.length()*factor));
                f=new Family(f.name(),f.rgb(),f.kind(),w,h,f.cover(),f.thickness(),f.density(),f.ores());
            }
            if(rules.radius>0 && distance<=rules.radius+Math.hypot(f.width(),f.length())/2)return null;
            return new Deposit(p.x(),p.z(),p.area(),f,p.seed());
        }
    }
    public final Region region;
    public final List<Deposit> starters;
    public final int sx,sz;
    private final long seed;
    private final Preset preset;
    public WorldPlan(RegionConfig cfg,long seed,Preset preset,int sx,int sz,BiPredicate<Integer,Integer> dry) {
        this.seed=seed;this.preset=preset;this.sx=sx;this.sz=sz;region=new Region(cfg,seed);
        starters=starts(seed,preset.rules,sx,sz,dry);
    }
    private WorldPlan(RegionConfig cfg,WorldPlan src) {
        region=new Region(cfg,src.seed);seed=src.seed;preset=src.preset;sx=src.sx;sz=src.sz;starters=src.starters;
    }
    public WorldPlan mapCopy(RegionConfig cfg){return new WorldPlan(cfg,this);}
    public static List<Deposit> starts(long seed,Rules r,int sx,int sz,BiPredicate<Integer,Integer> dry) {
        if(r.radius==0)return List.of();
        var rng=new SplittableRandom(seed^0xbb67ae8584caa73bL);
        double phase=rng.nextDouble(2*Math.PI);int x=sx,z=sz;
        for(int i=0;i<24;i++) {
            double angle=phase+i*2.39996323;int dist=rng.nextInt(r.min,r.max+1);
            x=sx+(int)Math.round(Math.cos(angle)*dist);z=sz+(int)Math.round(Math.sin(angle)*dist);
            if(dry.test(x,z))break;
        }
        return r.starter.at(rng.nextLong(),r.ores,x,z,dry);
    }
    public List<Deposit> query(int x,int z,int endX,int endZ) {
        List<Deposit> out=new ArrayList<>();
        for(var p:starters)if(p.x()>=x&&p.x()<endX&&p.z()>=z&&p.z()<endZ)out.add(p);
        out.addAll(preset.rules.starter.nearby(seed,preset.rules,sx,sz,x,z,endX,endZ));
        for(var raw:region.query(x,z,endX,endZ)) {
            var p=preset.apply(raw,seed,sx,sz);if(p!=null)out.add(p);
        }
        return out;
    }
}
