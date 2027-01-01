package tsu.geology.mod;

import io.netty.buffer.Unpooled;
import java.nio.file.*;
import java.util.*;
import tsu.geology.*;
import tsu.geology.mod.MapSheet.View;
import tsu.geology.mod.api.GeologyMap;

public class MapChecks {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception {
        var root=Path.of("profiles/playable");var props=new Properties();RegionConfig cfg;
        try(var in=Files.newBufferedReader(root.resolve("region.properties"))){cfg=RegionConfig.load(in);}
        try(var in=Files.newInputStream(root.resolve("transport.properties"))){props.load(in);}
        // Replay the accepted sites of QA 0.6.1, not a reconstruction of its terrain.
        var sites=List.of("799,-126","702,-126","768,-221","877,-193","880,-69","767,-31");
        var plan=new WorldPlan(cfg,42,WorldPlan.Preset.read(props,"standard","standard"),768,-144,(x,z)->sites.contains(x+","+z));
        StationChecks.run(plan.mapCopy(cfg));
        SurveyChecks.run(cfg,props);
        RigChecks.run();
        LogChecks.run();
        ZoneChecks.run();
        var view=new View(768,-144,8000,8000);var buf=Unpooled.buffer();
        View.CODEC.encode(buf,view);check(View.CODEC.decode(buf).equals(view)&&!buf.isReadable());
        var data=MapSheet.sample(plan.mapCopy(cfg),view);check(!data.truncated());
        MapSheet.CODEC.encode(buf,data);int bytes=buf.readableBytes();
        var decoded=MapSheet.CODEC.decode(buf);check(decoded.marks().equals(data.marks())&&decoded.view().equals(view)&&!buf.isReadable());
        check(Arrays.equals(decoded.atlas().grid(),data.atlas().grid())&&decoded.atlas().sites().equals(data.atlas().sites()));
        for(int i=0;i<decoded.marks().size();i++)check(Arrays.equals(decoded.atlas().fields().get(i).pixels(),data.atlas().fields().get(i).pixels()));
        check(bytes<1048576);
        var expected=plan.query(-7600,-8500,9100,8200).stream().filter(d->Math.abs(d.x()-768)<=8000+d.family().width()/2 && Math.abs(d.z()+144)<=8000+d.family().length()/2).toList();
        check(expected.size()==data.marks().size()&&expected.size()>100);
        for(int i=0;i<expected.size();i++){
            var d=expected.get(i);var m=data.marks().get(i);
            check(m.x()==d.x() && m.z()==d.z() && m.width()==d.family().width() && m.length()==d.family().length());
            check(m.resources().equals(String.join("/",d.family().ores().ids())) && m.quarry()==Starter.quarry(d));
        }
        var first=data.marks().getFirst();check(first.quarry()&&first.primary().equals("Fe"));
        check(data.marks().stream().limit(6).map(m->m.x()+","+m.z()).toList().equals(sites));
        var leads=List.of("Fe","Cu","Coal");
        for(int i=0;i<6;i++)check(data.marks().get(i).primary().equals(leads.get(i%3)));
        for(int delta:new int[]{-1,1}){
            var edge=new View(first.x()+delta*(first.width()/2+5),first.z(),5,10);
            check(MapSheet.sample(plan.mapCopy(cfg),edge).marks().contains(first));
        }
        var cache=new MapCache();var a=cache.request(view,1);check(a!=null && cache.request(view,400000000)==null);
        var next=cache.request(new View(-20000,0,500,500),500000000);check(next!=null);
        cache.accept(MapSheet.sample(plan.mapCopy(cfg),a));check(cache.sheet==null);
        var reply=MapSheet.sample(plan.mapCopy(cfg),next);cache.accept(reply);check(cache.sheet==reply && cache.request(next,3000000000L)==null);
        cache.reset();cache.accept(reply);check(cache.sheet==null && cache.request(view,2)!=null);
        check(MapCache.pixel(-3,-8,2,320)==170 && MapCache.pixel(-3,-8,.2,320)==161);
        for(int w:new int[]{320,427,640,1920})check(2*(8+164*MapCache.panelScale(w))<w);
        try {new View(Integer.MIN_VALUE,0,1,1);throw new AssertionError();}catch(IllegalArgumentException ok){}
        view.write(buf);buf.writeBoolean(false).writeInt(MapSheet.LIMIT+1);
        try {MapSheet.CODEC.decode(buf);throw new AssertionError();}catch(IllegalArgumentException ok){}
        buf.clear();
        var close=MapSheet.sample(plan.mapCopy(cfg),new View(799,-126,512,512));
        var field=close.atlas().fields().getFirst();check(field.n()==28&&field.start()&&field.radius()==128);
        var start=plan.starters.getFirst();var geo=new Geology(start.family().profile(start.seed()),true);
        for(int i=0;i<28;i++)for(int j=0;j<28;j++){
            var body=geo.body(i-14,j-14,AtlasData.REF);
            check(field.inside(i,j)==(body.bottom()<=body.top()));
            if(field.inside(i,j)){
                check(field.value(i,j,0)==64-body.top());check(field.value(i,j,1)==body.top()-body.bottom()+1);
                check(field.value(i,j,2)==Math.round((geo.probability(body.top(),AtlasData.REF)+geo.probability(body.bottom(),AtlasData.REF))*50));
            }
        }
        check(field.value(14,14,1)>60&&field.mix().contains("Fe 60%"));
        for(int i=0;i<48;i++)for(int j=0;j<48;j++){
            var province=plan.region.province(768-8000+(2*i+1)*8000/48,-144-8000+(2*j+1)*8000/48);
            check(decoded.atlas().sites().get(decoded.atlas().grid()[i+j*48]).name().equals(province.type().name()));
        }
        var sample=new Probe(true,-663,69,-619,List.of("Fe"),new byte[Probe.SIZE],new byte[Probe.SIZE]);
        Arrays.fill(sample.cells(),(byte)Probe.STONE);
        sample.cells()[Probe.index(0,-10,0)]=Probe.ORE;sample.model()[Probe.index(0,-10,0)]=1;
        check(sample.summary().contains("Fe:1"));sample.cells()[Probe.index(-10,-10,10)]=Probe.ORE;
        sample.cells()[Probe.index(10,10,-10)]=Probe.UNKNOWN;
        check(sample.summary().contains("9260/9261")&&sample.summary().contains("Fe:2"));
        Probe.CODEC.encode(buf,sample);int probeBytes=buf.readableBytes();var copy=Probe.CODEC.decode(buf);
        check(!buf.isReadable()&&copy.summary().equals(sample.summary())&&copy.cell(0,-10,0)==Probe.ORE&&copy.planned(0,-10,0));
        check(Probe.index(-10,-32,-10)==0&&Probe.index(10,10,10)==Probe.SIZE-1);
        check(!copy.planned(0,0,0)&&copy.x()==-663&&copy.y()==69&&copy.z()==-619);
        check(copy.column().contains("Fe ↓10 (Y=59) · в пробе"));
        copy.cells()[Probe.index(0,-10,0)]=Probe.STONE;copy.cells()[Probe.index(0,-11,0)]=Probe.ORE;
        check(copy.column().contains("↓11 (Y=58) · ниже пробы"));
        copy.cells()[Probe.index(0,-8,0)]=Probe.ORE;check(copy.column().contains("↓8 (Y=61) · в пробе"));
        copy.cells()[Probe.index(0,-1,0)]=Probe.UNKNOWN;check(copy.column().contains("неполные"));
        for(boolean enabled:new boolean[]{true,false}){Probe.CODEC.encode(buf,Probe.toggle(enabled));check(Probe.CODEC.decode(buf).enabled()==enabled);}
        System.out.println("Probe checks PASS: "+probeBytes+" bytes; "+copy.summary());
        buf.release();check(GeologyMap.lastSheet().isEmpty());
        System.out.println("Map checks PASS: "+expected.size()+" marks, "+bytes+" bytes; "+first);
    }
}
