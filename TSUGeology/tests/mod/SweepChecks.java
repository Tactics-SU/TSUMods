package tsu.geology.mod;

import java.util.*;
import net.minecraft.nbt.*;
import static tsu.geology.mod.MapChecks.check;

public final class SweepChecks {
    public static void main(String[] args)throws Exception{
        int positions=0,reloads=0;
        for(int r=2;r<=Pit.MAX;r++)for(int depth=0;depth<2;depth++)for(int mode=0;mode<4;mode++){
            var s=new Sweep();var visited=new HashSet<Pit.Cell>();int prior=-1;double reach=0;
            int n=Pit.area(r);
            for(int i=0;i<n;i++){
                boolean bucket=switch(mode){case 0->false;case 1->true;case 2->i%2==0;default->i%17<8;};
                int id=s.next(r,depth,bucket);var c=Pit.cell(r,0,id);
                check(visited.add(c)&&c.forward()>0&&c.right()*c.right()+c.forward()*c.forward()<=r*r);
                if(mode==0)check(c.equals(Pit.cell(r,depth,i)));
                if(mode==1){
                    var lane=Sweep.lane(r,id);
                    check(lane.number()>prior||lane.number()==prior&&lane.reach()<=reach);
                    check(c.right()*c.right()+c.forward()*c.forward()-lane.reach()*lane.reach()<=2.25+1e-8);
                    prior=lane.number();reach=lane.reach();
                }
                if(i%11==0){
                    s.lock(id);var saved=new CompoundTag();s.save(saved);s=new Sweep();s.load(saved,r,depth,i);
                    check(s.next(r,depth,!bucket)==id);reloads++;
                }
                s.mark(id);positions++;
            }
            for(int u=-r;u<=r;u++)for(int v=1;v<=r;v++)check(visited.contains(new Pit.Cell(u,v))==(u*u+v*v<=r*r));
            for(int i=0;i<n;i++){
                s.load(new CompoundTag(),r,depth,i);check(Pit.cell(r,0,s.next(r,depth,false)).equals(Pit.cell(r,depth,i)));
            }
        }
        var bad=new CompoundTag();bad.putLongArray("worked",new long[]{-1L});
        var damaged=new Sweep();damaged.load(bad,4,0,3);check(!damaged.valid());
        System.out.println("Sweep PASS: positions="+positions+", locked reloads="+reloads);
        var solo=TagParser.parseTag("{radius:8,bottomRadius:4,designLayers:8,layer:8,index:4,slot0:{count:44}}");
        var shape=Pit.restore(solo,solo.getInt("radius"),17);int layer=solo.getInt("layer"),index=solo.getInt("index");
        var sweep=new Sweep();int r=shape.radius(layer);sweep.load(solo,r,layer,index);
        var c=Pit.cell(r,0,sweep.next(r,layer,false));
        check(c.right()==2&&c.forward()==1&&layer==8);
        int items=6*64+solo.getCompound("slot0").getInt("count");
        check(items==428&&items==shape.volume(layer)+index&&shape.volume(17)-items==176);
        var wheel=WorkHead.ROTOR;var bucket=WorkHead.BUCKET;
        check(wheel.ticks(.5f)>bucket.ticks(.5f)&&wheel.ticks(2)<bucket.ticks(2)&&wheel.ticks(50)>wheel.ticks(2));
        for(var h:WorkHead.values()){
            int cost=h==wheel?80:48,life=h==wheel?8192:4096;
            check(!h.funded(cost-1,false)&&h.funded(cost,false)&&h.funded(0,true));
            int energy=life*cost,wear=0;
            for(int i=0;i<life;i++){
                check(h.afterCut(energy,true)==energy&&h.wear(wear,true)==wear);
                energy=h.afterCut(energy,false);wear=h.wear(wear,false);check((wear>=h.life)==(i==life-1));
            }
            check(energy==0);
        }
        ExcavatorChecks.run();
        System.out.println("Legacy cursor PASS: synthetic inventory, 428 items, 176 left; FE, wear, speed PASS");
    }
}
