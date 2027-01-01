package tsu.geology.sim;

import tsu.geology.*;
import tsu.geology.Region.Deposit;
import tsu.geology.Geology.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static java.lang.Math.*;

/** No game adapter. Each mode changes one more variable, keeping the regional RNG. */
final class Industrial {
    enum Mode {
        CONTROL("Контроль 0.12.2"), TABLE("Только профиль"), FILL("+ заполнение"), PLANE("+ наклон"),
        LEVELS("+ горизонты"), DEEP("Горизонты + размеры");
        boolean horizons(){return this==LEVELS||this==DEEP;}
        final String label;
        Mode(String s){label=s;}
        public String toString(){return label;}
    }
    static Reader read(String path){return new InputStreamReader(Objects.requireNonNull(Industrial.class.getResourceAsStream("/profiles/"+path+".properties")),StandardCharsets.UTF_8);}
    static RegionConfig config(Mode mode)throws IOException{
        String path=switch(mode){case CONTROL->"playable/region";case DEEP->"industrial/resized";default->"industrial/region";};
        try(var in=read(path)){return RegionConfig.load(in);}
    }
    static WorldPlan.Preset preset(String name)throws IOException{
        Properties p=new Properties();try(var in=read("playable/transport")){p.load(in);}
        return WorldPlan.Preset.read(p,name,name);
    }
    static final Scene.Ground REF=new Scene.Ground(64,-60,0,0);
    static final class Lens {
        final Deposit d;
        final Geology geo;
        final int rx,rz;
        final boolean constant,plane;
        final Horizon horizon;
        final int absoluteRoof;
        final double slopeX,slopeZ;
        final long seed;
        Lens(Deposit d,long seed,Mode mode){
            this.d=d;this.seed=seed;
            var f=d.family();geo=new Geology(f.profile(d.seed()),Starter.is(d));
            rx=f.width()/2;rz=f.length()/2;
            plane=!Starter.is(d)&&(mode==Mode.PLANE||mode.horizons());
            constant=plane||(!Starter.is(d)&&mode==Mode.FILL);
            horizon=mode.horizons()&&plane?Horizon.draw(d):Horizon.SHALLOW;
            double angle=new SplittableRandom(d.seed()).nextDouble(2*PI);
            double grade=f.ores().ids().contains("Coal")?.045:.12;
            slopeX=grade*cos(angle);slopeZ=grade*sin(angle);
            absoluteRoof=horizon==Horizon.SHALLOW?0:horizon.roof(d,slopeX,slopeZ);
        }
        static final Column UNCUT=new Scene.Ground(64,-256,0,0);
        int roof(int anchor){return horizon==Horizon.SHALLOW?anchor-d.family().cover():absoluteRoof;}
        Body raw(int u,int v,int anchor){
            var b=geo.body(u,v,UNCUT);
            int dy=roof(anchor)-(64-d.family().cover())+(int)round(u*slopeX+v*slopeZ);
            return new Body(b.top()+dy,b.bottom()+dy);
        }
        Body shape(int u,int v,Column c,int anchor){
            if(!plane)return geo.body(u,v,c);
            var b=raw(u,v,anchor);
            return new Body(min(c.surface(),b.top()),max(c.floor(),b.bottom()));
        }
        double expected(Body b,Column c){
            if(b.bottom()>b.top())return 0;
            double p=constant?d.family().density()*.01:.5*(geo.probability(b.top(),c)+geo.probability(b.bottom(),c));
            return (b.top()-b.bottom()+1)*p;
        }
        double estimate(){
            int w=d.family().width(),h=d.family().length(),nx=min(12,w),nz=min(12,h);double sum=0;
            for(int i=0;i<nx;i++)for(int j=0;j<nz;j++){
                int u=(2*i+1)*w/(2*nx)-rx,v=(2*j+1)*h/(2*nz)-rz;
                sum+=expected(shape(u,v,REF,64),REF);
            }
            return sum*w*h/(nx*nz);
        }
        // Sample at depth zero for a constant chance. Keep the original fill and ore RNG streams.
        record AtSurface(int surface) implements Column {
            public int floor(){return surface-1;}
            public boolean replaceable(int y){return true;}
        }
        static final Column[] FLAT=new Column[Scene.HEIGHT];
        static {Arrays.setAll(FLAT,i->new AtSurface(i+Scene.LOW));}
        int ore(int u,int y,int v,Column c,Body b){
            if(!c.replaceable(y))return -1;
            double draw=geo.mineral(u,y,v,constant?FLAT[y-Scene.LOW]:c,b);
            return draw<0?-1:d.family().ores().index(draw);
        }
        boolean touches(int x,int z,int size){return x<d.x()+rx&&x+size>d.x()-rx&&z<d.z()+rz&&z+size>d.z()-rz;}
        int anchor(){return Scene.terrain(d.x(),d.z(),seed).surface();}
        void generate(int cx,int cz,Region.Placement out){
            if(!touches(cx*16,cz*16,16))return;
            if(!constant){d.generate(cx,cz,(x,z)->Scene.terrain(x,z,seed),out);return;}
            int a=anchor();
            for(int x=max(cx*16,d.x()-rx);x<min(cx*16+16,d.x()+rx);x++)
                for(int z=max(cz*16,d.z()-rz);z<min(cz*16+16,d.z()+rz);z++){
                    int u=x-d.x(),v=z-d.z();var c=Scene.terrain(x,z,seed);var b=shape(u,v,c,a);
                    for(int y=b.bottom();y<=b.top();y++){
                        int i=ore(u,y,v,c,b);if(i>=0)out.put(x,y,z,i);
                    }
                }
        }
    }
    record Stats(int eligible,int[] ores,int exposed,int[] eligibleBands,int[] filledBands,int minCover,int maxCover){
        int total(){return Arrays.stream(ores).sum();}
        double fill(){return 100.0*total()/max(1,eligible);}
    }
    final Mode mode;
    final WorldPlan plan;
    final long seed;
    final List<Lens> bodies=new ArrayList<>(),cuts=new ArrayList<>();
    final Map<Long,List<Sample>> cache=new LinkedHashMap<>(128,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<Long,List<Sample>> entry){return size()>128;}
    };
    Industrial(long seed,String preset,Mode mode,int ox,int oz)throws IOException{
        this.mode=mode;this.seed=seed;
        plan=new WorldPlan(config(mode),seed,preset(preset),ox,oz,(x,z)->true);
        int r=8192+WorldPlan.MAX_SIDE;
        for(var d:plan.query(ox-r,oz-r,ox+r+1,oz+r+1)){
            var l=new Lens(d,seed,mode);bodies.add(l);if(Starter.quarry(d))cuts.add(l);
        }
    }
    int surface(int x,int z){
        int cut=0;
        for(var l:cuts){var d=l.d;if(abs(x-d.x())<=10&&abs(z-d.z())<=10)cut=max(cut,Starter.cut(x-d.x(),z-d.z(),d.seed()));}
        return Scene.terrain(x,z,seed).surface()-cut;
    }
    record Sample(int x,int y,int z,String id,Lens owner){}
    List<Sample> chunk(int cx,int cz){
        long k=((long)cx<<32)^(cz&0xffffffffL);var old=cache.get(k);if(old!=null)return old;
        var out=new ArrayList<Sample>();var seen=new BitSet();int[] heights=new int[256];Arrays.fill(heights,Integer.MIN_VALUE);
        for(var l:bodies)l.generate(cx,cz,(x,y,z,i)->{
            int p=(z&15)*16+(x&15),index=(y-Scene.LOW)*256+p;
            if(heights[p]==Integer.MIN_VALUE)heights[p]=surface(x,z);
            if(y<=heights[p]&&!seen.get(index)){
                seen.set(index);out.add(new Sample(x,y,z,l.d.family().ores().ids().get(i),l));
            }
        });
        cache.put(k,out);return out;
    }
    Stats stats(Lens l){
        var d=l.d;int n=0,exposed=0,lo=Integer.MAX_VALUE,hi=-1,a=l.anchor();
        int[] counts=new int[d.family().ores().ids().size()],bands=new int[4],filled=new int[4];
        for(int u=-l.rx;u<l.rx;u++)for(int v=-l.rz;v<l.rz;v++){
            int x=d.x()+u,z=d.z()+v;var c=Scene.terrain(x,z,seed);var b=l.shape(u,v,c,a);int top=surface(x,z);
            for(int y=b.bottom();y<=min(b.top(),top);y++)if(c.replaceable(y)){
                n++;bands[min(3,(top-y)/16)]++;
            }
        }
        for(int i=(d.x()-l.rx)>>4;i<=(d.x()+l.rx-1)>>4;i++)for(int j=(d.z()-l.rz)>>4;j<=(d.z()+l.rz-1)>>4;j++){
            int[] heights=new int[256];Arrays.fill(heights,Integer.MIN_VALUE);
            for(var s:chunk(i,j))if(s.owner==l){
                int k=(s.z&15)*16+(s.x&15);if(heights[k]==Integer.MIN_VALUE)heights[k]=surface(s.x,s.z);
                int depth=heights[k]-s.y;if(depth==0)exposed++;
                lo=min(lo,depth);hi=max(hi,depth);filled[min(3,depth/16)]++;
                counts[d.family().ores().ids().indexOf(s.id)]++;
            }
        }
        return new Stats(n,counts,exposed,bands,filled,hi<0?-1:lo,hi);
    }
}
