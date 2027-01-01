package tsu.geology.sim;
import static tsu.geology.sim.Drilling.*;
import static tsu.geology.sim.Shapes.check;
import java.util.*;

public class DrillChecks {
    public static void main(String[] args)throws Exception{
        var site=new Site(-17,-1);
        var rig=new Drilling(new Ground(){
            public int surface(Site p){return 3;}
            public Block read(Site p,int y){return switch(y){
                case 3,2 -> new Block(Material.ROCK);
                case 1 -> new Block(Material.ORE,"Fe");
                case 0 -> new Block(Material.VOID);
                case -1 -> new Block(Material.WATER);
                case -2 -> new Block(Material.LOST);
                case -3 -> new Block(Material.HARD);
                default -> new Block(Material.BED);
            };}
        });
        var h=rig.install(site);rig.start(80);rig.advance(14);rig.pause();
        var first=rig.history.getFirst();check(first.metres()==1&&first.state()==State.PAUSE);
        rig.install(new Site(0,0));check(rig.install(site)==h&&rig.moves==2);
        rig.power=60;rig.start(80);rig.advance(90);check(h.state==State.POWER&&h.metres==2);
        rig.rods=3;rig.power=40000;rig.start(80);rig.advance(100);check(h.state==State.RODS&&h.metres==3);
        rig.rods=161;rig.start(80);rig.advance(1000);
        check(h.state==State.BOTTOM&&h.metres==7&&h.log.size()==6&&h.ticks==69&&rig.spent==770);
        check(first.intervals().getFirst().to()==0&&h.log.getFirst().to()==1&&h.log.getLast().bottom()==-3);
        check(first.well().equals(h.id)&&!first.positive()&&rig.history.getLast().positive());
        var w=new Industrial(78,"rail",Industrial.Mode.DEEP,0,0);
        int count=0;
        for(int x=-850;x<-802;x+=3){
            int z=704;var p=new Site(x,z);var a=new Drilling(scene(w));var b=new Drilling(scene(w));
            var one=a.install(p);var two=b.install(p);a.start(80);a.advance(5000);check(one.metres==81);
            a.start(160);a.advance(5000);b.start(160);while(two.state==State.RUN)b.advance(1);
            check(one.state==State.BOTTOM&&one.log.equals(two.log)&&one.energy==two.energy&&one.ticks==two.ticks);
            var actual=new HashMap<Integer,String>();for(var block:w.chunk(x>>4,z>>4))if(block.x()==x&&block.z()==z)actual.put(block.y(),block.id());
            check(one.collar-one.metres+1==Scene.terrain(x,z,w.seed).floor());
            for(var i:one.log)for(int y=i.top();y>=i.bottom();y--){check(i.block().ore().equals(actual.getOrDefault(y,"")));count++;}
        }
        System.out.println("Drill PASS: pause/move/FE/rods/bed/history; 16 lines, actual blocks="+count);
    }
}
