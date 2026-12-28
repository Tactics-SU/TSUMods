package tsu.geology;

import java.util.*;
import static tsu.geology.RegionConfig.*;

/** Deterministic descriptors, independent of the requested viewport. */
public final class Region {
    public record Site(int x,int z,Province type) {}
    public record Area(int x,int z,Site site,District type) {}
    public record Deposit(int x,int z,Area area,Family family,long seed) {
        public void generate(int cx,int cz,Geology.Terrain terrain,Placement sink) {
            int dx=cx*16-x,dz=cz*16-z;
            int rx=family.width()/2,rz=family.length()/2;
            if(dx>=rx || dz>=rz || dx< -rx-15 || dz< -rz-15) return;
            var geo=new Geology(family.profile(seed),Starter.is(this));
            for(int i=0;i<256;i++) {
                int u=dx+(i&15),v=dz+(i>>4);
                if(u< -rx || u>=rx || v< -rz || v>=rz)continue;
                var c=terrain.column(x+u,z+v);
                var b=geo.body(u,v,c);
                for(int y=b.bottom();y<=b.top();y++) {
                    double roll=geo.mineral(u,y,v,c,b);
                    if(roll>=0) sink.put(x+u,y,z+v,family.ores().index(roll));
                }
            }
        }
    }
    public interface Placement { void put(int x,int y,int z,int component); }
    private final RegionConfig cfg;
    private final long seed;
    private final Map<Long,Site> sites=new HashMap<>();
    public Region(RegionConfig cfg,long seed) { this.cfg=cfg;this.seed=seed; }
    private Random stream(int i,int j,int salt) {
        long k=seed+0x9e3779b97f4a7c15L*i+0xd1b54a32d192ed03L*j+salt;
        return new Random((k^(k>>>32))*0x94d049bb133111ebL);
    }
    private Site site(int i,int j) {
        long key=((long)i<<32)|(j&0xffffffffL);
        Site s=sites.get(key);
        if(s==null) {
            int step=cfg.provinceStep();Random r=stream(i,j,1);
            s=new Site(i*step+r.nextInt(step),j*step+r.nextInt(step),cfg.types().get(cfg.provinces().pick(r)));
            sites.put(key,s);
        }
        return s;
    }
    public Site province(int x,int z) {
        int a=Math.floorDiv(x,cfg.provinceStep()), b=Math.floorDiv(z,cfg.provinceStep());
        long best=Long.MAX_VALUE;Site found=null;
        for(int i=a-2;i<=a+2;i++) for(int j=b-2;j<=b+2;j++) {
            Site s=site(i,j);long u=x-s.x,v=z-s.z,d=u*u+v*v;
            if(d<best) {best=d;found=s;}
        }
        return found;
    }
    // Half-open rectangle; each district is generated in full before clipping.
    public List<Deposit> query(int x0,int z0,int x1,int z1) {
        int step=cfg.districtStep();var result=new ArrayList<Deposit>();
        for(int i=Math.floorDiv(x0,step);i<=Math.floorDiv(x1-1,step);i++)
            for(int j=Math.floorDiv(z0,step);j<=Math.floorDiv(z1-1,step);j++) {
                Random r=stream(i,j,2);
                int x=i*step+r.nextInt(step/5,step-step/5);
                int z=j*step+r.nextInt(step/5,step-step/5);
                Site s=province(x,z);
                District d=cfg.districts().get(s.type.districts().pick(r));
                if(r.nextInt(100)>=d.chance()) continue;
                int radius=d.radius();
                Area area=new Area(x,z,s,d);
                var kept=new ArrayList<Deposit>();
                for(int n=0;n<d.attempts();n++) {
                    double angle=r.nextDouble()*2*StrictMath.PI, dist=radius*StrictMath.sqrt(r.nextDouble());
                    int u=x+(int)(dist*StrictMath.cos(angle)),v=z+(int)(dist*StrictMath.sin(angle));
                    Family family=cfg.families().get(d.families().pick(r));
                    long localSeed=r.nextLong();
                    // Keep the 192² detail window inside its owning cell, independent of neighbours.
                    if(u-i*step<96 || (i+1)*step-u<96 || v-j*step<96 || (j+1)*step-v<96) continue;
                    if(!province(u,v).equals(s)) continue;
                    if(kept.stream().anyMatch(p->Math.abs(p.x-u)<192 && Math.abs(p.z-v)<192)) continue;
                    var p=new Deposit(u,v,area,family,localSeed);kept.add(p);
                    if(u>=x0 && u<x1 && v>=z0 && v<z1) result.add(p);
                }
            }
        return List.copyOf(result);
    }
}
