package su.tactics.tsupollution.observe;

import java.util.*;
import su.tactics.tsupollution.*;
import static su.tactics.tsupollution.Ventilation.*;

public final class VentCheck {
    private static final Node VENT=new Node(Kind.VENT,61), DUCT=new Node(Kind.DUCT,48), STACK=new Node(Kind.STACK,3), PUMP=new Node(Kind.PUMP,63);
    private static Pos p(int x){return new Pos(x,64,0);}
    public static void main(String[] args) {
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
        world.put(p(-1),CLOSED);v.invalidate(p(-1));
        for(int i=30;i>=1;i--) {
            v=Ventilation.restore(v.snapshot());
            assert v.route(root,7,read).exits().equals(List.of(new Exit(p(i),5,true))) : i;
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
        var machine=new net.minecraft.core.BlockPos(1,63,0);
        for(int tick=0;tick<20;tick++) {
            Release.apply(field,ecology,meter,survey,null,null,exits,machine,Meter.Source.BURN,0.1,1,"furnace","coal");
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
        Release.apply(field,ecology,meter,survey,null,null,List.of(),machine,Meter.Source.BURN,2,1,"furnace","coal");
        assert field.pending()==3 && meter.calls(Meter.Source.BURN)==21;
        System.out.println("PASS split fractional x1.5, 3 cells, 3 hotspots, map, 1 event per debit, local fallback");
    }
}
