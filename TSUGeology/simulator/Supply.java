package tsu.geology.sim;

import tsu.geology.*;
import tsu.geology.WorldPlan.Preset;
import tsu.geology.Region.Deposit;
import tsu.geology.RegionConfig.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Logistics uses the same deposits as the detail view. No regional voxel storage. */
final class Supply {
    record Settings(List<Preset> presets,List<String> starters,int walk,int radius,int seeds) {
        static Settings load(String profile) throws IOException {
            Properties p=new Properties();
            boolean game="@playable".equals(profile);
            Path file=profile==null||game?null:Path.of(profile).resolveSibling("transport.properties");
            try(Reader r=file!=null && Files.exists(file)?Files.newBufferedReader(file):
                    new InputStreamReader(Supply.class.getResourceAsStream(game?"/profiles/playable/transport.properties":"/profiles/transport.properties"),StandardCharsets.UTF_8)) {p.load(r);}
            var starters=List.of(p.getProperty("start.ores","").strip().split("\\s*,\\s*",-1));
            if(starters.stream().anyMatch(String::isBlank))throw new IllegalArgumentException("start.ores");
            return new Settings(List.of(read(p,"standard","Стандартный"),read(p,"rail","Железнодорожный")),
                    starters,number(p,"start.radius",16000),number(p,"supply.radius",16000),number(p,"batch.seeds",1000));
        }
        private static int number(Properties p,String key,int max) {
            int v=Integer.parseInt(p.getProperty(key));
            if(v<1 || v>max)throw new IllegalArgumentException(key+": 1.."+max);
            return v;
        }
        private static Preset read(Properties p,String id,String name) {
            return Preset.read(p,id,name);
        }
    }
    record Field(Deposit p,double total,Set<String> exposed) {
        double amount(String ore) {
            if(ore==null)return total;
            var mix=p.family().ores();int i=mix.ids().indexOf(ore);
            return i<0?0:total*mix.values().get(i)/mix.total();
        }
        double distance(int x,int z){return Math.hypot(p.x()-x,p.z()-z);}
    }
    private static double estimate(Deposit p,long seed,Geology g) {
        int w=p.family().width(),h=p.family().length();
        int stride=Starter.is(p)?Math.max(w,h):12;
        int nx=Math.min(w,stride),nz=Math.min(h,stride);
        double sum=0;
        for(int i=0;i<nx;i++)for(int j=0;j<nz;j++) {
            int u=(2*i+1)*w/(2*nx)-w/2,v=(2*j+1)*h/(2*nz)-h/2;
            Scene.Ground c=Scene.terrain(p.x()+u,p.z()+v,seed);
            var b=g.body(u,v,c);
            // Linear probability over a vertical interval, minus synthetic cave cells.
            int lo=b.bottom(),hi=b.top();
            if(lo>hi)continue;
            sum+=(hi-lo+1)*(g.probability(lo,c)+g.probability(hi,c))*.5;
            if(c.radius2()>0) {
                int middle=(int)Math.floor(c.tunnel());
                int reach=(int)Math.ceil(Math.sqrt(c.radius2()));
                for(int y=Math.max(lo,middle-reach);y<=Math.min(hi,middle+reach);y++)
                    if(!c.replaceable(y))sum-=g.probability(y,c);
            }
        }
        return Math.max(0,sum)*w*h/(nx*nz);
    }
    static Field survey(Deposit p,long seed) {
        Family f=p.family();Geology g=new Geology(f.profile(p.seed()),Starter.is(p));
        Set<String> exposed=new HashSet<>();
        if(f.cover()==0) {
            for(int u=-f.width()/2;u<f.width()/2;u++)for(int v=-f.length()/2;v<f.length()/2;v++) {
                var c=Scene.terrain(p.x()+u,p.z()+v,seed);
                double roll=g.mineral(u,c.surface(),v,c,g.body(u,v,c));
                if(roll>=0)exposed.add(f.ores().ids().get(f.ores().index(roll)));
            }
        }
        return new Field(p,estimate(p,seed,g),Set.copyOf(exposed));
    }
    static List<Field> fields(List<Deposit> input,long seed,Preset preset) {
        var out=new ArrayList<Field>();
        for(var p:WorldPlan.starts(seed,preset.rules(),0,0,(x,z)->true))out.add(survey(p,seed));
        int half=Regional.HALF;
        for(var p:preset.rules().starter().nearby(seed,preset.rules(),0,0,-half,-half,half,half))out.add(survey(p,seed));
        for(var raw:input) {
            var p=preset.apply(raw,seed,0,0);
            if(p!=null)out.add(survey(p,seed));
        }
        return List.copyOf(out);
    }
    record Selection(List<Field> manual,List<Field> industrial,Map<String,Double> reserves) {}
    static Selection analyze(List<Field> data,String ore,int x,int z,int radius) {
        List<Field> manual=new ArrayList<>(),industrial=new ArrayList<>();
        Map<String,Double> totals=new TreeMap<>();
        for(Field field:data) {
            var f=field.p.family();
            if(ore!=null && !f.ores().ids().contains(ore))continue;
            if(ore==null?!field.exposed.isEmpty():field.exposed.contains(ore))manual.add(field);
            if(f.kind()!=Kind.surface && field.total>0)industrial.add(field);
            if(field.distance(x,z)<=radius)for(String id:f.ores().ids())
                if(ore==null || id.equals(ore)) totals.merge(id,field.amount(id),Double::sum);
        }
        Comparator<Field> order=Comparator.comparingDouble(v->v.distance(x,z));
        manual.sort(order);industrial.sort(order);
        return new Selection(manual,industrial,totals);
    }
    static boolean start(List<Field> data,Settings settings,int x,int z) {
        var missing=new HashSet<>(settings.starters);
        for(Field f:data)if(!f.exposed.isEmpty() && f.distance(x,z)<=settings.walk)missing.removeAll(f.exposed);
        return missing.isEmpty();
    }
    static boolean clipped(int x,int z,int radius){return Math.max(Math.abs(x),Math.abs(z))+radius>=Regional.HALF;}
}
