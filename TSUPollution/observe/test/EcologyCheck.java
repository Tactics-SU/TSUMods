package su.tactics.tsupollution.observe;

import java.util.*;
import su.tactics.tsupollution.*;

public class EcologyCheck {
    static void step(Pollution p) {
        for(int i=1;i<40;i++) p.tick();
        var b=p.tick();assert Math.abs(b.error())<1e-6;
    }
    static void check() throws Exception {
        var p=new Pollution("trial");var d=new Depletion();p.depletion(d);
        p.emit(0,0,0,12);step(p);assert d.size()==0; // no damage to unknown terrain
        p.sample(0,0,1,1);d.absorptionDamage(false);step(p);assert d.size()==0;
        p.emit(0,0,0,10);
        var control=Pollution.restore(p.snapshot());var low=new Depletion();low.absorptionDamage(false);control.depletion(low);
        d.absorptionDamage(true);step(p);step(control);
        assert d.size()==1 && d.damage(0,0,p.elapsed())>low.damage(0,0,control.elapsed());
        assert p.total()==control.total(); // injury changes the next step only
        var copy=Pollution.restore(p.snapshot());var restored=Depletion.restore(d.snapshot(),copy.elapsed());copy.depletion(restored);
        for(int i=0;i<600;i++){step(copy);step(p);}
        assert p.total()==0 && Arrays.equals(p.snapshot(),copy.snapshot()) && Arrays.equals(d.snapshot(),restored.snapshot());
        double scar=d.damage(0,0,p.elapsed()+720000);
        assert scar>0 && scar<=d.damage(0,0,p.elapsed());
        p.emit(0,0,0,20);p.transport(1800,.05,30);step(p);
        assert p.storage().cells()==1 && d.damage(0,0,p.elapsed())>scar;
        double prior=p.total();p.transport(3600,.06,3);assert p.total()==prior;
        p=Pollution.restore(p.snapshot());step(p);assert p.storage().cells()==5;
        assert Math.abs(p.total()-(prior-1./30)*Math.pow(.5,2./3600))<1e-9;
        p=new Pollution("front");var e=new Ecology(p,Survey.ObserveRates.RATES,12000,1);
        for(int i=0;i<1300;i++)p.emit(i*16,0,0,12);
        step(p);int reads=0;
        for(int i=0;i<3800;i++) {
            e.offerFrontier();int n=e.refresh((x,z)->x==22?Optional.empty():Optional.of(new Ecology.Cover(0,256,0,0,1)));
            assert n<=1;reads+=n;p.tick();
        }
        assert reads==1299 && p.profile(22,0).estimated();
        System.out.println("PASS dose flag, unknown, restart, pause, recovery, transport and bounded frontier");
    }
    static void run(int half,int pe,boolean enabled) {
        var p=new Pollution("trial");p.transport(half,.02,15);
        var damage=new Depletion();damage.absorptionDamage(enabled);p.depletion(damage);
        int edge=pe<=2?0:2;
        // Pre-measured plain, with paved sources. The outer bound is checked below.
        for(int x=-32;x<=32;x++)for(int z=-32;z<=32;z++)p.sample(x,z,Math.max(Math.abs(x),Math.abs(z))<=edge?.4:1,1);
        int front=999,steps=8*1800;
        for(int i=1;i<=steps;i++) {
            for(int x=-edge;x<=edge;x++)for(int z=-edge;z<=edge;z++)p.emit(x*16,0,z*16,pe*4./30/((2*edge+1)*(2*edge+1)));
            step(p);
            if(i>=steps-300){int r=0;while(p.concentration(edge+r+1,0)>=1)r++;front=Math.min(front,r*16);}
            assert p.concentration(32,0)==0;
        }
        if(pe<=2) assert damage.size()==0 : "small source damage";
        double outer=damage.damage(edge+1,0,p.elapsed()), center=damage.damage(0,0,p.elapsed());
        int clear=0;while(p.total()>0){step(p);if(++clear>18000)throw new AssertionError("clear");}
        System.out.printf(Locale.ROOT,"half=%d PE=%d dose=%b front=%d center=%.2f edge=%.2f clear=%.2f%n",half,pe,enabled,front,center*100,outer*100,clear/30.);
    }
    public static void main(String[] args) throws Exception {
        check();
        for(int pe:new int[]{1,2,35,165,300})for(int half:new int[]{600,1800,3600})for(boolean enabled:new boolean[]{false,true})run(half,pe,enabled);
    }
}
