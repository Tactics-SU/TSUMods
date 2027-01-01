package tsu.geology.mod;

import java.util.*;
import static tsu.geology.mod.DeepModel.*;

public final class DeepChecks {
    static final String DIM="minecraft:overworld";
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static DeepModel world(Mask mask){return new DeepModel(42,-64,DIM,mask,Craftoria.families,(x,z)->65);}
    static final Mask NONE=new Mask(Set.of());
    public static void main(String[] args){
        var a=world(NONE);var b=world(NONE);
        var sites=a.query(-8192,-8192,8192,8192);
        check(sites.size()>1024&&sites.size()<=MapSheet.LIMIT);
        check(Craftoria.minerals.size()==22&&Craftoria.families.size()==14);
        var builder=new DeepSheet(a,new MapSheet.View(0,0,8192,8192),true);
        while(!builder.step()){};
        var sheet=builder.finish();var buffer=io.netty.buffer.Unpooled.buffer();
        sheet.write(buffer);int bytes=buffer.readableBytes();
        var copy=MapSheet.read(buffer);
        check(!copy.truncated()&&copy.marks().equals(sheet.marks())&&copy.marks().size()>1024&&bytes<524288&&buffer.readableBytes()==0);
        buffer.release();System.out.println("DEEP map: "+copy.marks().size()+" marks / "+bytes+" bytes");
        var sums=new HashMap<Mineral,Integer>();
        for(var f:Craftoria.families)for(var p:f.parts())sums.merge(p.mineral(),p.weight(),Integer::sum);
        for(var m:Craftoria.minerals)check(sums.get(m)==m.abundance());
        for(var s:sites.reversed()){
            var f=s.family();int x=s.x(),z=s.z();
            check(b.query(x-f.width()/2,z-f.length()/2,x+f.width()/2,z+f.length()/2).equals(List.of(s)));
            check(a.lens(s).roof==b.lens(s).roof);
        }
        long cells=0;
        for(var f:Craftoria.families)for(int seed=0;seed<12;seed++){
            var lens=new Lens(new Site(-1,-17,seed,f),-55,-64);
            for(int i=-f.width()/2;i<f.width()/2;i++)for(int j=-f.length()/2;j<f.length()/2;j++){
                var body=lens.body(i-1,j-17);if(body.top()<body.bottom())continue;
                check(body.bottom()>=-60);cells++;
            }
        }
        var mask=Mask.parse(List.of("tsugeology-mask-v1",DIM+" -1 -2","other:level 0 0"));
        check(!mask.allows(DIM,-1,-2)&&mask.allows(DIM,0,0)&&mask.allows("other:level",-1,-2));
        for(var lines:List.of(List.of("bad"),List.of("tsugeology-mask-v1","invalid"),List.of("tsugeology-mask-v1",DIM+" 0 0",DIM+" 0 0"))){
            try{Mask.parse(lines);throw new AssertionError();}catch(IllegalArgumentException expected){}
        }
        var lens=new Lens(new Site(-1,-17,42,Craftoria.families.getFirst()),65,-64);
        var holes=new HashSet<Mask.Cell>();
        for(int x=-10;x<10;x++)for(int z=-8;z<8;z++)if(x!=-6&&x!=4)holes.add(new Mask.Cell(DIM,x,z));
        var cut=world(new Mask(holes));
        var exact=new Forecast(cut,-1,-17,0,false);exact.integrate(lens,1);
        var coarse=new Forecast(cut,-1,-17,0,false);coarse.integrate(lens,4);
        check(coarse.sources.stream().anyMatch(s->s.x()<0)&&coarse.sources.stream().anyMatch(s->s.x()>0));
        for(var s:coarse.sources)check(Math.abs(s.x())>=64);
        double full=exact.sources.stream().mapToDouble(Forecast.Source::strength).sum();
        double sample=coarse.sources.stream().mapToDouble(Forecast.Source::strength).sum();
        check(Math.abs(1-sample/full)<.03);
        var forecast=new Forecast(a,0,0,0,true);int ticks=0;while(!forecast.ready())ticks++;
        check(ticks>0&&ticks<256&&!forecast.sources.isEmpty());
        System.out.printf(Locale.ROOT,"DeepChecks PASS: sites=%d columns=%d split error=%.5f forecast=%d steps%n",sites.size(),cells,Math.abs(1-sample/full),ticks+1);
    }
}
