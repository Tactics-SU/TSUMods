package tsu.geology.mod;

import tsu.geology.Geology;
import java.util.*;
import java.util.function.IntBinaryOperator;

/** Server-confined. One instance per world, dimension and immutable profile. */
final class DeepModel {
    record Mineral(String name,String stone,String slate,int abundance,double mag,double em,double gr) {
        double contrast(int method){return switch(method){case 0->mag;case 1->em;case 2->gr;default->throw new IllegalArgumentException();};}
    }
    record Part(Mineral mineral,int weight) {}
    record Family(String name,int group,int width,int length,int thickness,int fill,int cover,
                  double slope,int shallow,int zero,int weight,List<Part> parts) {
        Mineral select(double u){
            for(var part:parts)if((u-=part.weight)<0)return part.mineral;
            return parts.getLast().mineral;
        }
        double contrast(int method){
            double sum=0;int total=0;
            for(var p:parts){sum+=p.weight*p.mineral.contrast(method);total+=p.weight;}
            return sum/total;
        }
    }
    record Site(int x,int z,long seed,Family family) {}
    record Mask(Set<Cell> excluded) {
        record Cell(String dimension,int x,int z) {}
        Mask {excluded=Set.copyOf(excluded);}
        boolean allows(String dimension,int cx,int cz){return !excluded.contains(new Cell(dimension,cx,cz));}
        static Mask parse(List<String> lines){
            if(lines.isEmpty()||!lines.getFirst().equals("tsugeology-mask-v1"))throw new IllegalArgumentException("mask version");
            var cells=new HashSet<Cell>();
            for(String line:lines.subList(1,lines.size())){
                String[] t=line.split(" ",-1);
                if(t.length!=3||!t[0].matches("[a-z0-9._-]+:[a-z0-9._/-]+")||
                    !cells.add(new Cell(t[0],Integer.parseInt(t[1]),Integer.parseInt(t[2]))))throw new IllegalArgumentException("mask row");
            }
            return new Mask(cells);
        }
    }
    static final Geology.Column REF=new Geology.Column(){
        public int surface(){return 0;} public int floor(){return -1024;} public boolean replaceable(int y){return true;}
    };
    static final class Lens {
        final Site site;final Geology shape;final int anchor,roof,total;final double sx,sz;
        Lens(Site s,int surface,int min){
            site=s;anchor=surface;var f=s.family;
            if(surface<min)throw new IllegalStateException("No terrain at DEEP anchor");
            total=f.parts.stream().mapToInt(Part::weight).sum();
            shape=new Geology(new Geology.Profile(s.seed,f.width,f.length,0,f.thickness,f.fill,0));
            double angle=new SplittableRandom(s.seed).nextDouble(2*Math.PI);
            sx=f.slope*StrictMath.cos(angle);sz=f.slope*StrictMath.sin(angle);
            double half=f.thickness*.5,tilt=Math.hypot(sx*f.width,sz*f.length)*.5;
            int safe=min+4+f.thickness-1+(int)Math.ceil(Math.hypot(half,tilt)-half)+2;
            var rng=new SplittableRandom(s.seed^0x214ac389715ea02dL);int h=rng.nextInt(100);
            roof=Math.max(safe,h<f.shallow?surface-f.cover:h<f.shallow+f.zero?f.thickness/2+rng.nextInt(-5,6):safe+rng.nextInt(4));
        }
        Geology.Body body(int x,int z){
            int a=x-site.x,b=z-site.z;var raw=shape.body(a,b,REF);
            int shift=roof+(int)Math.round(a*sx+b*sz);
            return new Geology.Body(raw.top()+shift,raw.bottom()+shift);
        }
        Mineral ore(int x,int y,int z){
            long key=site.seed+x*0x9e3779b97f4a7c15L+z*0xd1b54a32d192ed03L+y*0x632be59bd9b4e019L;
            return unit(key+2)*100<site.family.fill?site.family.select(unit(key+3)*total):null;
        }
        private static double unit(long x){
            x=(x^(x>>>30))*0xbf58476d1ce4e5b9L;x=(x^(x>>>27))*0x94d049bb133111ebL;
            return ((x^(x>>>31))>>>11)*0x1.0p-53;
        }
    }
    final Mask mask;final String dimension;final long seed;final int min;
    final List<Family> families;final int weight;
    private final IntBinaryOperator height;
    private final Map<Site,Lens> lenses=cache(4096);
    private record Slot(int x,int z,int pass) {}
    private final Map<Slot,Optional<Site>> slots=cache(32768);
    private static <K,V> Map<K,V> cache(int limit){return new LinkedHashMap<>(128,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<K,V> e){return size()>limit;}
    };}
    DeepModel(long seed,int min,String dimension,Mask mask,List<Family> families,IntBinaryOperator height){
        this.seed=seed;this.min=min;this.dimension=dimension;this.mask=mask;this.families=List.copyOf(families);this.height=height;
        weight=families.stream().mapToInt(Family::weight).sum();
        if(weight<=0||weight>90000)throw new IllegalArgumentException("district capacity");
    }
    boolean allowed(int cx,int cz){return mask.allows(dimension,cx,cz);}
    Lens lens(Site s){return lenses.computeIfAbsent(s,k->new Lens(k,height.applyAsInt(k.x,k.z),min));}
    private long key(int x,int z,long salt){return seed+salt+x*0x9e3779b97f4a7c15L+z*0xd1b54a32d192ed03L;}
    private Family draw(SplittableRandom r,int group){
        int sum=0;for(var f:families)if(group<0||f.group==group)sum+=f.weight;
        int k=r.nextInt(sum);
        for(var f:families)if((group<0||f.group==group)&&(k-=f.weight)<0)return f;
        throw new AssertionError();
    }
    int province(int x,int z){return draw(new SplittableRandom(key(Math.floorDiv(x,3456),Math.floorDiv(z,3456),1357)),-1).group;}
    private Site initial(int a,int b){
        var r=new SplittableRandom(key(a,b,27183));if(r.nextInt(90000)>=weight)return null;
        int x=a*384+192,z=b*384+192;int group=province(x,z);
        var district=new SplittableRandom(key(Math.floorDiv(a,3),Math.floorDiv(b,3),6221));
        var f=draw(district,district.nextInt(100)<60?group:-1);
        if(r.nextInt(4)==0)f=draw(district,district.nextInt(100)<60?group:-1);
        return new Site(x+r.nextInt(-32,33),z+r.nextInt(-32,33),r.nextLong(),f);
    }
    // Same-colour slots never touch. Recursion only visits earlier passes, even across districts.
    private Site slot(int a,int b,boolean moved){
        int pass=moved?2*(a&1)+(b&1):-1;var id=new Slot(a,b,pass);
        var found=slots.get(id);if(found!=null)return found.orElse(null);
        Site s=moved?slot(a,b,false):initial(a,b);
        if(moved&&s!=null){
            var r=new SplittableRandom(s.seed^77231);
            attempts:for(int n=0;n<24;n++){
                int x=a*384+192+r.nextInt(-191,192),z=b*384+192+r.nextInt(-191,192);
                for(int u=a-1;u<=a+1;u++)for(int v=b-1;v<=b+1;v++){
                    if(u==a&&v==b)continue;
                    var t=slot(u,v,2*(u&1)+(v&1)<pass);
                    if(t!=null&&2*Math.abs(t.x-x)<s.family.width+t.family.width&&2*Math.abs(t.z-z)<s.family.length+t.family.length)continue attempts;
                }
                s=new Site(x,z,s.seed,s.family);break;
            }
        }
        slots.put(id,Optional.ofNullable(s));return s;
    }
    List<Site> query(int left,int top,int right,int bottom){
        var out=new ArrayList<Site>();
        for(int a=Math.floorDiv(left-160,384);a<=Math.floorDiv(right+159,384);a++)
            for(int b=Math.floorDiv(top-160,384);b<=Math.floorDiv(bottom+159,384);b++){
                var s=slot(a,b,true);if(s==null)continue;
                int w=s.family.width/2,h=s.family.length/2;
                if(s.x+w>left&&s.z+h>top&&s.x-w<right&&s.z-h<bottom)out.add(s);
            }
        return out;
    }
}
