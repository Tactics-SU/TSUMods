package su.tactics.tsupollution.observe;

import java.util.*;
import su.tactics.tsupollution.*;
import static su.tactics.tsupollution.Ventilation.*;

public final class VentCheck {
    private static final Node VENT=new Node(Kind.VENT,61), DUCT=new Node(Kind.DUCT,48), STACK=new Node(Kind.STACK,3), PUMP=new Node(Kind.PUMP,63);
    private static Pos p(int x){return new Pos(x,64,0);}
    private static double config(String setting) throws Exception {
        var data=new com.electronwill.nightconfig.toml.TomlParser().parse("globalEmissionMultiplier=2.5\n"+setting);
        Observe.SERVER.correct(data);
        var ctor=Class.forName("net.neoforged.fml.config.LoadedConfig").getDeclaredConstructor(
                com.electronwill.nightconfig.core.CommentedConfig.class,java.nio.file.Path.class,
                net.neoforged.fml.config.ModConfig.class);
        ctor.setAccessible(true);
        Observe.SERVER.acceptConfig((net.neoforged.fml.config.IConfigSpec.ILoadedConfig)ctor.newInstance(data,null,null));
        assert Double.valueOf(2.5).equals(data.get("globalEmissionMultiplier"));
        return Observe.LOCAL_PERCENT.get();
    }
    private static void split(List<Exit> exits,double percent,double multiplier,double local,double each) {
        var f=new Pollution("split");f.multiplier(multiplier);
        var meter=new Meter();var survey=new Survey(0);
        var ecology=new Ecology(f,Survey.ObserveRates.RATES,12000,1);
        var machine=new net.minecraft.core.BlockPos(1,63,0);
        Release.apply(f,ecology,meter,survey,null,null,exits,percent,machine,Meter.Source.BURN,100,17,"test","fuel");
        var reference=new Pollution("split");
        reference.emit(1,63,0,local);
        for(var e:exits)reference.emit(e.target().x(),e.target().y(),e.target().z(),each);
        assert meter.calls(Meter.Source.BURN)==1 && meter.units(Meter.Source.BURN)==17;
        assert Math.abs(meter.dose(Meter.Source.BURN)-100*multiplier)<1e-10;
        assert Math.abs(f.pending()-100*multiplier)<1e-10;
        for(int i=1;i<=40;i++) {
            var balance=f.tick();reference.tick();
            if(i==40)assert Math.abs(balance.error())<1e-10;
        }
        assert f.hotspots().count()==reference.hotspots().count();
        for(int x=-3;x<=5;x++) {
            var actual=f.hotspots().detail(x,0,100).entries();
            var expected=reference.hotspots().detail(x,0,100).entries();
            assert actual.size()==expected.size();
            for(int j=0;j<actual.size();j++) {
                var a=actual.get(j);var b=expected.get(j);
                assert a.x()==b.x() && a.y()==b.y() && a.z()==b.z() && a.lastTick()==b.lastTick();
                assert Math.abs(a.recent()-b.recent())<1e-10 && Math.abs(a.history()-b.history())<1e-10:a+" != "+b;
            }
            assert Math.abs(f.concentration(x,0)-reference.concentration(x,0))<1e-10;
        }
    }
    public static void main(String[] args) throws Exception {
        assert config("")==1.;
        for(double d:new double[]{0.,1.,.25,100.})assert config("ventilationLocalPercent="+d)==d;
        for(String bad:List.of("-1.0","101.0","'bad'")) {
            double d=config("ventilationLocalPercent="+bad);assert d>=0 && d<=100;
        }
        var world=new HashMap<Pos,Node>();
        Reader read=q->world.getOrDefault(q,AIR);
        var v=new Ventilation();
        world.put(p(0),VENT);
        for(int i=1;i<32;i++)world.put(p(i),DUCT);
        world.put(p(32),new Node(Kind.DUCT,18));
        Pos cap=p(32).step(UP);world.put(cap,STACK);
        var root=p(0);var path=v.route(root,0,read);
        assert path.exits().equals(List.of(new Exit(cap,UP,false)));
        long start=System.nanoTime();
        for(int i=0;i<100000;i++)assert v.route(root,1,q->{throw new AssertionError();})==path;
        System.out.println("cached 100000 calls ns="+(System.nanoTime()-start));
        world.put(p(10),UNKNOWN);v.invalidate(p(10));
        var unloaded=v.route(root,2,read);assert unloaded.incomplete() && unloaded.exits().isEmpty();
        world.put(p(10),CLOSED);v.invalidate(p(10));assert v.route(root,3,read).exits().isEmpty();
        world.put(p(10),PUMP);v.invalidate(p(10));world.put(p(10).step(UP),CLOSED);
        assert v.route(root,4,read).equals(path);
        world.put(p(10),DUCT);world.remove(p(10).step(UP));v.clearCache();
        world.put(p(-1),PUMP);assert v.route(root,5,read).exits().size()==2;
        world.remove(p(31));world.put(p(30),new Node(Kind.DUCT,16));v.invalidate(p(31));
        assert v.route(root,6,read).exits().equals(List.of(new Exit(p(-1),UP,false)));
        split(v.route(root,6,read).exits(),1,1,1,99); // reserve over leak
        world.put(p(-1),CLOSED);v.invalidate(p(-1));
        for(int i=30;i>=1;i--) {
            v=Ventilation.restore(v.snapshot());
            assert v.route(root,7,read).exits().equals(List.of(new Exit(p(i),5,true))) : i;
            split(v.route(root,7,read).exits(),1,1,1,99);
            world.remove(p(i));
            if(i>1)world.put(p(i-1),new Node(Kind.DUCT,16));
        }
        v.invalidate(p(1));assert v.route(root,8,read).exits().equals(List.of(new Exit(root,5,true)));
        for(int i=1;i<32;i++)world.put(p(i),DUCT);
        v.invalidate(p(1));assert v.route(root,9,read).equals(path);
        // Closed new stub is not a break. A cycle visits each node only once.
        world.put(p(4),new Node(Kind.DUCT,56));world.put(p(5),new Node(Kind.DUCT,56));
        world.put(p(4).step(3),new Node(Kind.DUCT,36));world.put(p(5).step(3),new Node(Kind.DUCT,20));
        v.clearCache();assert v.route(root,12,read).equals(path);
        var clean=new Ventilation();world.remove(p(12));assert clean.route(root,12,read).exits().isEmpty();
        assert new Ventilation().route(root,0,q->DUCT).exits().isEmpty();
        assert new Ventilation().route(root,0,q->PUMP).incomplete();
        System.out.println("PASS routing cache, cycle, branch, disabled, unloaded, 31 ruptures, restore, repair, limit");
        var field=new Pollution("test");field.multiplier(1.5);
        var meter=new Meter();var survey=new Survey(0);
        var ecology=new Ecology(field,Survey.ObserveRates.RATES,12000,1);
        var exits=List.of(new Exit(p(-17),UP,false),new Exit(p(32),UP,false),new Exit(p(64),UP,false));
        split(exits,0,1.5,0,50);
        split(exits,1,1.5,1.5,49.5);
        split(exits.subList(0,2),1,1,1,49.5);
        split(exits,100,1,100,0);
        split(exits,1,0,0,0);
        split(List.of(),1,1,100,0);
        split(path.exits(),.25,1,.25,99.75);
        split(List.of(new Exit(p(1),UP,false)),1,1,1,99);
        split(List.of(new Exit(new Pos(1,62,0),UP,false)),1,1,1,99);
        var machine=new net.minecraft.core.BlockPos(1,63,0);
        var cleanAir=new Pollution("local");cleanAir.sample(0,0,60,0);
        Release.apply(cleanAir,new Ecology(cleanAir,Survey.ObserveRates.RATES,12000,1),new Meter(),null,
                null,null,path.exits(),1,machine,Meter.Source.BURN,100,1,"test","fuel");
        for(int i=0;i<40;i++)cleanAir.tick();
        assert cleanAir.concentration(0,0)==0 && cleanAir.hotspots().detail(0,0,1).entries().size()==1;
        System.out.println("PASS ventilation percent: server TOML, reserve, leaks, 0/0.25/1/100, mass, cells, local absorption");
        for(int tick=0;tick<20;tick++) {
            Release.apply(field,ecology,meter,survey,null,null,exits,0,machine,Meter.Source.BURN,0.1,1,"furnace","coal");
            field.tick();
        }
        assert meter.calls(Meter.Source.BURN)==20 && meter.units(Meter.Source.BURN)==20;
        assert Math.abs(meter.dose(Meter.Source.BURN)-3)<1e-12;
        assert Math.abs(field.total()+field.pending()-3)<1e-12;
        assert field.concentration(0,0)==0 && field.hotspots().count()==3;
        var reference=new Pollution("test");
        for(int x:new int[]{-17,32,64})reference.emit(x,64,0,1);
        for(int i=0;i<40;i++){reference.tick();if(i>=20)field.tick();}
        for(int cx:new int[]{-2,2,4})assert Math.abs(field.concentration(cx,0)-reference.concentration(cx,0))<1e-12;
        assert Cloud.around(field,0,0).tiles().size()==3;
        Release.apply(field,ecology,meter,survey,null,null,List.of(),1,machine,Meter.Source.BURN,2,1,"furnace","coal");
        assert field.pending()==3 && meter.calls(Meter.Source.BURN)==21;
        System.out.println("PASS split fractional x1.5, 3 cells, 3 hotspots, map, 1 event per debit, local fallback");
    }
}
