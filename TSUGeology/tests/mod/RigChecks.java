package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import tsu.geology.mod.api.CoreSample;
import static tsu.geology.mod.MapChecks.check;

final class RigChecks {
    static String rock(int d){return switch(d){
        case 0->Bore.SOIL;case 1,2->Bore.AIR;case 5->Bore.FLUID;case 6->Bore.LOST;
        case 10,11->"+Fe";case 112->"+Cu";case 126->Bore.STOP;default->d<64?Bore.ROCK:Bore.HARD;
    };}
    static void automatic(){
        for(boolean creative:new boolean[]{false,true}){
            var h=new Bore();h.target=Bore.limit(1,70,-64);h.toggle(creative);
            if(!creative){h.step(1,RigChecks::rock);check(h.afterStep(true)==Bore.Delivery.HOLD);h.energy=60000;}
            h.step(1,RigChecks::rock);h.toggle(false);check(h.afterStep(false)==Bore.Delivery.HOLD);
            h=Bore.load(h.save());h.toggle(creative);
            for(int t=0;t<500&&h.run;t++)h.step(1,RigChecks::rock);
            check(h.size()==8&&h.afterStep(true)==Bore.Delivery.PACK);
            var first=CoreCodec.encode(h,BlockPos.ZERO,20);h.packed();check(h.afterStep(false)==Bore.Delivery.HOLD&&!h.canPack());
            h.target=Bore.limit(2,70,-64);h.toggle(creative);
            for(int t=0;t<500&&h.run;t++)h.step(2,d->d>=11?Bore.STOP:rock(d));
            check(h.bottom&&h.size()==11&&h.afterStep(true)==Bore.Delivery.PACK&&CoreCodec.decode(first).orElseThrow().lastDepth()==7);
            var empty=new Bore();empty.toggle(true);empty.step(1,d->Bore.STOP);check(empty.afterStep(true)==Bore.Delivery.RETURN_EMPTY);
        }
        System.out.println("Delivery PASS: pause, no FE, resume, rods, early stop, prior core unchanged, empty return");
    }
    static void run(){
        automatic();
        for(String rock:List.of(Bore.AIR,Bore.SOIL,Bore.FLUID,Bore.ROCK,Bore.HARD,"+Fe")){
            int units=Bore.duration(rock);
            for(boolean creative:new boolean[]{false,true}){
                var test=new Bore();test.target=0;test.energy=1000;test.toggle(creative);int t=0;
                while(test.run&&t<200){test.step(1,d->rock);t++;if(t==1)test=Bore.load(test.save());}
                check(test.size()==1&&t==(creative?Math.ceilDiv(units,10):4*units));
                check(test.energy==1000-(creative?0:8*units));
            }
        }
        var legacy=new Bore().save();legacy.remove("quarter");legacy.putInt("credit",7);check(Bore.load(legacy).credit==7&&Bore.load(legacy).quarter==0);
        legacy.putInt("quarter",4);check(Bore.load(legacy)==null);
        var at=new BlockPos(-16,86,32);
        var actual=new HashSet<>(RigLayout.positions(at,Direction.SOUTH).values());
        check(actual.equals(Set.of(at.below(),at,at.north(),at.south(),at.north().east(),at.north().west(),at.above(),at.above(2),at.above(3))));
        for(var f:Direction.Plane.HORIZONTAL){
            var positions=RigLayout.positions(at,f);
            var rear=at.relative(f.getOpposite());
            check(positions.get("well").equals(at)&&positions.get("ground").equals(at.below()));
            check(positions.get("console").equals(at.relative(f))&&positions.get("receiver").equals(rear));
            check(positions.get("west").equals(rear.relative(f.getClockWise())));
            check(positions.get("east").equals(rear.relative(f.getCounterClockWise())));
            check(RigLayout.anchor(positions.get("console"),f,1).equals(at));
            check(RigLayout.anchor(positions.get("receiver"),f,-1).equals(at));
            check(positions.get("mast_1").equals(at.above())&&positions.get("mast_2").equals(at.above(2))&&positions.get("drive").equals(at.above(3)));
            check(new HashSet<>(positions.values()).size()==9);
        }
        System.out.println("Rig orientation PASS: N/E/S/W, fixed housing coordinates and panel/receiver return path");
        int ticks=0,price=0;
        for(boolean fast:new boolean[]{false,true}){
            check(Bore.limit(0,70,-64)==-1&&Bore.limit(12,70,-64)==95&&Bore.limit(64,70,-64)==134);
            check(Bore.wear("+Fe")==2&&Bore.wear(Bore.AIR)==0&&Bore.wear(Bore.ROCK)==1);
            var b=new Bore();b.toggle(false);check(b.step(1,RigChecks::rock)==0&&b.status()==12);
            b.energy=8;for(int q=0;q<4;q++){check(b.step(1,RigChecks::rock)==2&&b.quarter==(q+1)%4);b=Bore.load(b.save());}
            check(b.size()==0&&b.credit==1);
            b.toggle(false);b.toggle(fast);
            b=Bore.load(b.save());check(b!=null&&b.run&&b.credit==1&&b.fast==fast);
            b.energy=fast?0:Bore.CAP-8;check(b.step(1,d->null)==0&&b.status()==13);
            int cycles=0;while(b.status()!=11&&cycles++<1200)b.step(1,RigChecks::rock);
            check(b.size()==8&&b.status()==11);b.toggle(false);check(b.canPack());
            var old=CoreCodec.encode(b,at.below(),999);b.packed=b.size();check(!b.canPack());
            b=Bore.load(b.save());check(!b.canPack()&&b.size()==8);b.toggle(fast);
            while(b.run&&cycles++<20000)b.step(20,RigChecks::rock);
            check(b.size()==81&&b.status()==9&&b.canPack());
            b.target=160;b.toggle(fast);while(b.run&&cycles++<36000)b.step(20,RigChecks::rock);
            check(b.size()==126&&b.status()==8&&!b.run);int energy=b.energy;b.toggle(fast);check(b.step(20,d->{throw new AssertionError();})==0&&energy==b.energy);
            if(!fast){ticks=cycles;price=Bore.CAP-energy;check(price==25008);}else check(energy==0&&Math.abs(40*cycles-ticks)<200);
            var a=CoreCodec.decode(old).orElseThrow();var record=CoreCodec.encode(b,at.below(),1001);
            var c=CoreCodec.decode(record).orElseThrow();check(c.well().equals(a.well())&&!c.sample().equals(a.sample())&&a.lastDepth()==7&&c.lastDepth()==125);
            check(c.collar().equals(at.below())&&c.bottom()&&c.time()==1001);
            int n=0;for(var v:c.intervals())for(int i=v.from();i<=v.to();i++){check(i==n++&&rock(i).equals(v.material()));}check(n==126);
            check(consumer.CoreReader.firstY(c,"Cu")==-27);
            var t=record.getCompound("rbCore");t.putByteArray("line",new byte[]{-1});check(CoreCodec.decode(record).isEmpty());
            var u=b.save();u.putInt("v",2);check(Bore.load(u)==null);u.putInt("v",1);u.putInt("credit",100);check(Bore.load(u)==null);
        }
        var b=new Bore();b.target=511;b.energy=Bore.CAP;b.toggle(true);
        for(int i=0;i<1000&&b.run;i++){b.energy=Bore.CAP;b.step(64,d->d%2==0?Bore.ROCK:Bore.AIR);}
        check(b.size()==512&&CoreCodec.decode(CoreCodec.encode(b,at,1)).orElseThrow().intervals().size()==512);
        System.out.println("RB-1 PASS: geometry, rods, credit, FE="+price+", survival x4 duration, creative unchanged, 126 samples, resume, stop, 512 intervals, consumer, invalid data");
    }
}
