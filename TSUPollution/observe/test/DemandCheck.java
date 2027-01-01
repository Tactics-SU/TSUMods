package su.tactics.tsupollution.observe;

import su.tactics.tsupollution.Pollution;
import java.util.Arrays;

public final class DemandCheck {
    static void near(double a,double b){assert Math.abs(a-b)<1e-10:a+" != "+b;}
    public static void main(String[] args)throws Exception {
        var p=new Pollution("test");
        p.emit(-1,74,2,1.0333333333333334);
        while(!p.transferDue())p.tick();
        p.register(-1,0,1,30);
        var r=new Pollution.Requests();
        var before=p.snapshot();
        assert r.add(-1,0,"a:1",30) && !r.add(-1,0,"a:1",1);
        assert r.add(-1,0,"b:1",60) && r.add(0,0,"a:1",30);
        assert Arrays.equals(before,p.snapshot());
        var b=p.tick(r);near(b.error(),0);near(b.consumed(),Math.pow(.5,2./600));
        near(p.receipt(-1,0,1),b.consumed()/4);
        for(int i=0;i<2;i++)near(r.receipt(-1,0,"a:1").orElseThrow(),b.consumed()/4);
        near(r.receipt(-1,0,"b:1").orElseThrow(),b.consumed()/2);
        near(r.receipt(0,0,"a:1").orElseThrow(),0);
        assert r.receipt(0,0,"b:1").isEmpty();
        try{r.add(0,0,"late",1);throw new AssertionError();}catch(IllegalStateException expected){}
        var meter=new Meter();meter.step(p,b,0);
        var copy=new Meter();copy.restore(meter.snapshot(),"");copy.restoreConsumed(meter.consumedSnapshot());
        assert copy.closeMinute(p).contains(" consumed="+b.consumed());
        assert !copy.closeMinute(p).contains(" consumed=") && copy.total(p).equals(meter.total(p));
        var restored=Pollution.restore(p.snapshot());
        for(var field:new Pollution[]{p,restored}){
            field.unregister(-1,0,1);field.addAir(-1,0,8);
            while(!field.transferDue())field.tick();
            near(field.tick().consumed(),0);
            while(!field.transferDue())field.tick();
            var cap=new Pollution.Requests();cap.add(-1,0,"a:1",30);
            near(field.tick(cap).consumed(),1);near(cap.receipt(-1,0,"a:1").orElseThrow(),1);
        }
        assert Arrays.equals(p.snapshot(),restored.snapshot());
        System.out.println("PASS demand: legacy competition, duplicates, quota, mass, expiry, meter, restart");
    }
}
