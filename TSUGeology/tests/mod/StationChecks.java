package tsu.geology.mod;

import java.util.*;
import su.tactics.multiblocks.api.Blueprint;
import su.tactics.multiblocks.api.Inspection;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import net.neoforged.bus.api.BusBuilder;
import io.netty.buffer.Unpooled;
import tsu.geology.WorldPlan;
import tsu.geology.mod.api.GroundPulse;
import static tsu.geology.mod.MapChecks.check;

class StationChecks {
    static void run(WorldPlan plan)throws Exception {
        ArchiveChecks.run();
        var shock=new Impact();
        check(Impact.gain(0)==1&&Impact.gain(16)==.5&&Impact.gain(32)==0&&Impact.gain(64)==0);
        check(Impact.lift(-1)==0&&Impact.lift(1)>.09&&Impact.lift(8)==0);
        check(shock.amplitude(50)==0);
        shock.strike(50,.5);shock.strike(50,1);shock.strike(50,.25);
        check(shock.amplitude(50)==1&&shock.amplitude(54)==.25);
        for(int i=1;i<8;i++)shock.strike(50+i,1);
        check(shock.amplitude(58)==0);
        shock.strike(90,.5);check(shock.amplitude(90)==.5&&shock.amplitude(89)==0);
        System.out.println("GS impulse: R32, recoil, overlap cap and decay PASS");
        // Geometry only, no Minecraft block registry in this JVM.
        var layout=StationLayout.create(i->null);
        var at=new BlockPos(-16,86,32);
        check(layout.cells().size()==13&&layout.origin().equals(BlockPos.ZERO));
        for(var cell:layout.cells()){
            var p=layout.world(at,net.minecraft.core.Direction.SOUTH,cell).subtract(at);
            if(p.getY()==-1){check(p.equals(BlockPos.ZERO.below())&&cell.kind()==Blueprint.Kind.SUPPORT);continue;}
            check(cell.kind()==Blueprint.Kind.PART);
            if(p.getX()!=0||p.getZ()!=0){
                check(p.getY()==0&&Math.abs(p.getX())<=1&&Math.abs(p.getZ())<=1&&cell.option("frame")!=null);
            }else check(cell.key().equals(List.of("shaker","console","sensor","mast").get(p.getY())));
            if(p.getY()==2)check(cell.choices().stream().map(Blueprint.Option::role).toList().equals(List.of("MAG","EM","GR")));
        }
        for(int i=0;i<3;i++){
            var r=new Inspection.Result(Inspection.Status.VALID,List.of(),Map.of(List.of("MAG","EM","GR").get(i),List.of(at.above(2))),List.of());
            check(StationLayout.fault(r)==0&&StationLayout.method(r)==i);
        }
        for(var e:Map.of("floor",3,"frame_-1_1",4,"shaker",2,"sensor",6,"mast",5).entrySet()){
            var issues=List.of(new Inspection.Issue(Inspection.Error.WRONG_PART,e.getKey(),at,null));
            check(StationLayout.fault(new Inspection.Result(Inspection.Status.INVALID,issues,Map.of(),List.of()))==e.getValue());
            check(StationLayout.fault(new Inspection.Result(Inspection.Status.UNLOADED,issues,Map.of(),List.of()))==1);
        }
        var props=new Properties();try(var in=StationChecks.class.getResourceAsStream("/profiles/playable/exploration.properties")){props.load(in);}
        var bus=BusBuilder.builder().build();var sink=new consumer.Receiver();bus.addListener(sink::pulse);
        var pos=new BlockPos(-1024,65,215);
        check(GS.transfer(0,0,0)==0&&GS.transfer(47,48,0)==0&&GS.transfer(53,48,0)==5);
        check(GS.transfer(300,0,0)==256&&GS.transfer(300,0,99998)==2&&GS.transfer(300,0,100000)==0);
        int count=0;
        for(int m=0;m<3;m++){
            var forecast=new Forecast(plan,768,-144,props,m);
            for(int s=0;s<9;s++){
                var a=new Scan();a.select(m,s);a.run=true;int duration=s==0?6000:s<=4?2400:3600;
                int cells=s==0?448:s<=4?112:224;
                check(a.ticks()==duration&&a.remaining==cells&&!a.tick(0,forecast::at));a.energy=Scan.CAP;
                int pulses=0;
                for(int t=0;t<duration;t++){
                    if(t==117){
                        int fe=a.energy;a.run=false;check(!a.tick(t,forecast::at)&&a.energy==fe);a.run=true;
                        var tag=new CompoundTag();GS.write(tag,a);Scan copy=new Scan();GS.read(tag,copy);
                        check(copy.energy==a.energy&&copy.nextPulse==a.nextPulse&&Arrays.equals(copy.map,a.map));a=copy;
                    }
                    check(a.ticks()==duration-t);
                    if(a.tick(t,forecast::at)){
                        check(t%40==0);pulses++;bus.post(new GroundPulse(null,pos,t,1.0/3));
                    }
                }
                check(!a.run&&!a.tick(duration,forecast::at)&&pulses==duration/40);
                check(a.energy==Scan.CAP-duration*16*(m+1));
                for(int i=0;i<3072;i++)check((a.map[i]!=Byte.MIN_VALUE)==(i/1024==m&&Scan.inside(s,i%1024)));
                var fast=new Scan();fast.select(m,s);fast.start(true);fast.energy=0;int bursts=0;
                for(int t=0;t<duration/10;t++){
                    if(t==17){var tag=new CompoundTag();GS.write(tag,fast);fast=new Scan();GS.read(tag,fast);check(fast.fast);}
                    check(fast.ticks()==duration/10-t);if(fast.tick(t,forecast::at))bursts++;
                }
                check(!fast.run&&fast.energy==0&&bursts==duration/400&&Arrays.equals(a.map,fast.map));
                a.select(m,0);check(a.ticks()==6000-cells*6000/448);
                var buf=Unpooled.buffer();var v=new StationNet.View(3,pos.asLong(),m,s,a.energy,a.ticks(),0,false,87878,true,Arrays.copyOfRange(a.map,m*1024,m*1024+1024));
                StationNet.View.CODEC.encode(buf,v);var copy=StationNet.View.CODEC.decode(buf);
                check(copy.dock()==87878&&Arrays.equals(v.sheet(),copy.sheet())&&v.pos()==copy.pos()&&copy.sector()==s&&copy.ticks()==a.ticks()&&!buf.isReadable());buf.release();count++;
            }
        }
        var partial=new Scan();partial.start(false);partial.energy=15;check(!partial.tick(1,i->0)&&partial.energy==15);
        partial.energy=17;check(partial.tick(2,i->0)&&partial.energy==1);partial.energy=95984;
        for(int i=0;i<6000;i++)partial.tick(3+i,j->0);
        check(partial.remaining==0&&partial.energy==0&&!partial.run);
        System.out.println("Creative ×10 PASS: 27 identical planes without FE, 12/18/30 seconds, real pulse cadence, partial energy");
        check(sink.count==2250);System.out.println("GS PASS: "+count+" scans, NBT resume, FE, independent bus sink="+sink.count);
    }
}
