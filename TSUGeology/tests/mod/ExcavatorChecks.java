package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import static tsu.geology.mod.MapChecks.check;

final class ExcavatorChecks {
    static void run(){
        for(var f:List.of(Direction.SOUTH,Direction.WEST,Direction.NORTH,Direction.EAST)){
            var body=new HashSet<BlockPos>();body.add(BlockPos.ZERO);
            for(int i=Quarry.BODY;i<Quarry.LEGS;i++)check(body.add(Quarry.offset(f,i)));
            for(int u=-2;u<=3;u++)for(int v=0;v<4;v++)for(int y=0;y<4;y++)
                check(body.contains(BlockPos.ZERO.relative(f.getClockWise(),u).relative(f,v).above(y)));
            check(body.size()==96);
            for(boolean legacy:new boolean[]{true,false}){
                for(int i=Quarry.LEGS;i<Quarry.RAISED_END;i++){
                    if(!Outriggers.belongs(i,legacy))continue;
                    int missing=i;check(!Outriggers.supported(legacy,k->k!=missing));
                    var at=Quarry.offset(f,i);check(body.add(at));
                    if(!legacy)check(at.getY()>=0);
                    if(i>=Quarry.ROOF)check(at.getY()==4&&body.contains(at.below(4)));
                    else if(i>=Quarry.END)check(body.contains(at.below()));
                    else if(i>=Quarry.LEGS+4)check(body.contains(at.above()));
                }
                check(body.size()==(legacy?104:128));
                for(var side:Direction.values()){
                    check(Quarry.port(f,side)==(side==Direction.DOWN||side==f.getOpposite()));
                    if(Quarry.port(f,side))check(!body.contains(BlockPos.ZERO.relative(side)));
                }
                var anchor=new BlockPos(-16,64,15);
                for(int i=Quarry.BODY;i<Quarry.RAISED_END;i++){
                    if(i>=Quarry.LEGS&&!Outriggers.belongs(i,legacy))continue;
                    var hit=anchor.offset(Quarry.offset(f,i));
                    check(hit.subtract(Quarry.offset(f,i)).equals(anchor));
                }
                check(Outriggers.supported(legacy,i->body.contains(Quarry.offset(f,i))));
                for(int i=Quarry.LEGS;i<Quarry.RAISED_END;i++)if(Outriggers.belongs(i,legacy))check(body.remove(Quarry.offset(f,i)));
                check(body.size()==96);
            }
            for(int i=Quarry.LEGS-1;i>=Quarry.BODY;i--)check(body.remove(Quarry.offset(f,i)));
            check(body.equals(Set.of(BlockPos.ZERO)));
        }
        for(int r=2;r<=32;r++){
            var s=new Sweep();var angles=new HashMap<Integer,Double>();
            for(int i=0;i<Pit.area(r);i++){
                int id=s.next(r,0,true);var lane=Sweep.lane(r,id);var c=Pit.cell(r,0,id);
                double axis=Sweep.axis(r,c.right(),c.forward());
                check(angles.computeIfAbsent(lane.number(),k->axis)==axis);
                check(Math.abs(c.right()*Math.sin(axis)+c.forward()*Math.cos(axis)-lane.reach())<1e-8);s.mark(id);
            }
        }
        var shape=new Pit.Shape(16,8,8);check(shape.volume(8)==1800);
        check(Pit.firstDepth(319)==-1&&Pit.firstDepth(65)==-13);
        var firstCut=new CompoundTag();firstCut.putInt("pendingCell",-1);check(!Pit.clearanceLocked(firstCut));
        firstCut.putInt("pendingCell",0);check(Pit.clearanceLocked(firstCut));
        firstCut.putInt("pendingCell",-1);firstCut.putBoolean("run",true);check(Pit.clearanceLocked(firstCut));
        var lastAir=new RotorFeed();check(lastAir.working(-2,16,0,c->true));lastAir.reset();check(!lastAir.working(-1,16,0,c->false));
        for(boolean bucket:new boolean[]{true,false}){
            var head=bucket?WorkHead.BUCKET:WorkHead.ROTOR;
            var material=new HashMap<BlockPos,String>();
            material.put(new BlockPos(0,77,1),"leaves");material.put(new BlockPos(0,76,1),"log");
            material.put(new BlockPos(0,65,1),"log");material.put(new BlockPos(-2,69,4),"overhang");
            material.put(new BlockPos(0,78,1),"above");material.put(new BlockPos(0,65,17),"outside");
            material.put(new BlockPos(0,65,0),"shore");material.put(new BlockPos(0,64,1),"pit");
            int energy=1000,damage=0,cells=0;
            for(int d=Pit.firstDepth(65);d<0;d++){
                var route=new Sweep();check(shape.radius(d)==16);
                for(int i=0;i<shape.size(d);i++){
                    int id=route.next(16,d,bucket);var c=Pit.cell(16,0,id);
                    if(i==63){var tag=new CompoundTag();route.save(tag);route=new Sweep();route.load(tag,16,d,i);check(route.next(16,d,bucket)==id);}
                    if(material.remove(new BlockPos(c.right(),64-d,c.forward()))!=null){energy=head.afterCut(energy,false);damage=head.wear(damage,false);}
                    route.mark(id);cells++;
                }
            }
            check(cells==4966&&damage==4&&energy==1000-4*head.fe&&new HashSet<>(material.values()).equals(Set.of("above","outside","shore","pit")));
        }
        System.out.println("Clearance PASS: old sockets, surface jacks, 24 roof cells, both routes 4966 each, height limit, reload, FE/wear");
        var sand=new HashSet<Integer>();for(int i=0;i<89;i++){
            int d=i%8;var sample=shape.at(d,i/8);
            sand.add(2048*d+32*(sample.right()+16)+sample.forward());
        }
        var pass=new Settling();pass.begin(8,true);int fe=64000,wear=0,visits=0;
        while(pass.active()){
            if(pass.waiting())continue;
            var c=shape.at(pass.depth,pass.index);visits++;
            boolean found=sand.remove(2048*pass.depth+32*(c.right()+16)+c.forward());
            if(found){fe=WorkHead.BUCKET.afterCut(fe,false);wear=WorkHead.BUCKET.wear(wear,false);}
            pass.advance(shape,8,found);
            if(visits%59==0){var tag=new CompoundTag();pass.save(tag);pass=new Settling();pass.load(tag,shape,8);}
        }
        check(sand.isEmpty()&&wear==89&&fe==59728&&visits==3600);
        pass.begin(8,false);int n=0,paid=0;
        while(pass.active()){
            if(pass.waiting())continue;
            check(pass.depth==7&&++n<=1170);boolean cut=!pass.checking();if(cut)paid++;pass.advance(shape,8,cut);
        }
        check(n==1170&&paid==1080);
        // A synthetic complete layer includes cells behind the legacy cursor.
        int[] rows=new int[16];
        for(int i=0;i<shape.size(0);i++){
            var c=shape.at(0,i);rows[c.forward()-1]|=1<<(c.right()+15);
        }
        var old=new CompoundTag();old.putIntArray("settling",new int[]{0,0,125,0,0,1});
        pass.load(old,shape,1);check(pass.index==0);pass.fan=true;
        int hits=0,strokes=0,behind=0,delay=0;boolean pulling=false;
        int[] perLane=new int[17];
        for(int i=0;i<125;i++){var c=shape.at(0,i);if((rows[c.forward()-1]&(1<<(c.right()+15)))!=0)behind++;}
        while(pass.active()){
            if(pass.waiting()){delay++;continue;}
            var c=pass.cell(shape);int bit=1<<(c.right()+15);boolean found=(rows[c.forward()-1]&bit)!=0;
            int lane=Sweep.lane(16,pass.id(shape)).number();
            if(found){
                if(!pulling){strokes++;pulling=true;}
                rows[c.forward()-1]&=~bit;hits++;perLane[lane]++;
            }
            pass.advance(shape,1,found);
            if(pass.endsStroke(shape,0,lane))pulling=false;
            if(pass.active()&&pass.index==125){var tag=new CompoundTag();pass.save(tag);pass=new Settling();pass.load(tag,shape,1);check(pass.fan);}
        }
        check(behind==125&&hits==382&&strokes==17&&Arrays.stream(rows).sum()==0&&delay==40);
        check(Arrays.stream(perLane).allMatch(count->count>0));
        for(int r=1;r<=32;r++){
            int first=Pit.area(r-1),count=Pit.area(r)-first;double prevAngle=0;
            for(int i=0;i<count;i++){
                var c=Pit.cell(r,0,first+i);var arc=Pit.arc(c.right(),c.forward());
                check(arc.reach()==Math.max(1,r-.5));
                if(i>0)check(Math.abs(arc.angle()-prevAngle-(r%2==0?1:-1)*Math.PI/count)<1e-10);
                prevAngle=arc.angle();
            }
        }
        var feed=new RotorFeed();
        for(int round=0;round<=2;round++){
            check(!feed.working(0,16,round,c->false));
            var last=Pit.cell(16,0,Pit.area(16)-1);
            check(feed.working(0,16,round,last::equals));
            check(feed.duration(true,6)==6);
            for(int j=0;j<20;j++)check(feed.working(0,16,round,c->false)&&feed.duration(false,0)==6);
            check(feed.duration(true,2)==2&&feed.duration(false,0)==2);
        }
        System.out.println("Cleanup PASS: 382 sand in "+strokes+" lanes, 125 behind cursor; constant arcs R1..32; bounded 12+verify");
        System.out.println("EK PASS: four facings, 96+8 legacy / 96+32 surface, missing feet, dismantle, straight lanes, 89 synthetic sand, FE=4272, reload, endless feed capped");
    }
}
