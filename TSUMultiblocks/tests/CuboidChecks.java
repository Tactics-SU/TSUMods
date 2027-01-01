package su.tactics.multiblocks.api;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.world.level.block.state.BlockState;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Cuboids.*;
import static su.tactics.multiblocks.api.Inspection.Status.*;

final class CuboidChecks extends Checks {
    int reads;
    @Override public BlockState getBlockState(BlockPos p){reads++;return super.getBlockState(p);}
    final Axis axis=new Axis(4,16,1);
    final Family family=new Family(id.withSuffix("_box"),axis,axis,axis,s->true,
        state->!current.equals("air"),state->current.equals("edge"),(s,p,r)->{
            String key=p.toShortString();
            return switch(r){
                case INSIDE -> Cell.air(key,p);
                case EDGE,CORNER -> Cell.part(key,p,opt("edge"));
                case CONTROLLER -> Cell.part(key,p,opt("anchor"));
                default -> p.equals(new BlockPos(1,1,s.depth()-1))?Cell.part(key,p,opt("port"),opt("wall")):
                    Cell.part(key,p,opt("wall"),opt("port"));
            };
        },s->List.of(new Limit("port",1,1)));
    BlockPos point(Shape s,int x,int y,int z){
        return at.relative(front.getCounterClockWise(),x-s.x()).above(y-s.y()).relative(front,-z);
    }
    void build(Shape s){
        world.clear();offline=null;
        for(int x=0;x<s.width();x++)for(int y=0;y<s.height();y++)for(int z=0;z<s.depth();z++){
            int n=(x==0||x==s.width()-1?1:0)+(y==0||y==s.height()-1?1:0)+(z==0||z==s.depth()-1?1:0);
            if(n!=0)world.put(point(s,x,y,z),n>1?"edge":"wall");
        }
        world.put(at,"anchor");world.put(point(s,1,1,s.depth()-1),"port");
    }
    Match scan(Shape last){reads=0;return family.scan(this,at,front,last,false);}
    void check(){
        assert !new Axis(4,16,2).allows(5);
        var small=family.defaultShape();var large=new Shape(16,16,16,14,14);
        int max=0;
        for(var f:Direction.Plane.HORIZONTAL){
            front=f;
            Shape last=null;
            for(var s:List.of(small,new Shape(4,5,4,1,1),new Shape(5,5,4,2,1),new Shape(5,5,6,2,1),large,small)){
                build(s);
                var near=point(s,s.width(),s.y(),1);
                world.put(near,"wall");offline=near;
                var m=scan(last);max=Math.max(max,reads);
                assert m.shape().equals(s)&&m.result().status()==VALID;
                assert m.result().positions("port").equals(List.of(point(s,1,1,s.depth()-1)));
                assert !s.contains(at,front,near)&&world.keySet().stream().filter(p->!p.equals(near)).allMatch(p->s.contains(at,front,p));
                offline=point(s,0,0,0);assert scan(s).result().status()==UNLOADED;
                offline=point(s,s.x(),s.y(),1);assert scan(s).result().status()==UNLOADED;
                offline=null;world.put(point(s,1,1,0).equals(at)?point(s,2,1,0):point(s,1,1,0),"port");
                assert scan(s).result().status()==INVALID;
                last=s;
            }
        }
        assert max<=4096+5*14+1;
        world.clear();world.put(at,"anchor");
        assert scan(null).shape().equals(small);
        var hint=new Shape(7,6,5,3,2);
        assert scan(hint).shape().equals(hint);
        world.put(point(hint,0,2,0),"edge");world.put(point(hint,6,2,0),"edge");
        var partial=scan(null);assert partial.shape().width()==7 && partial.result().status()==INVALID;
        world.put(point(hint,1,2,1),"wall");assert scan(hint).shape().equals(hint);
        build(hint);
        world.entrySet().removeIf(e->!e.getValue().equals("anchor")&&!e.getValue().equals("edge"));
        var skeleton=scan(null);
        assert skeleton.shape().equals(hint)&&skeleton.result().status()==INVALID;
        world.put(point(hint,0,2,3),"edge");
        assert scan(small).shape().equals(small);
        build(hint);offline=point(hint,0,0,0);
        var unknown=scan(small);
        assert unknown.shape().equals(small)&&unknown.result().status()==UNLOADED;
        build(hint);world.remove(point(hint,0,0,0));assert scan(null).result().status()==INVALID;
        build(hint);world.put(point(hint,1,1,1),"wall");assert scan(null).result().status()==INVALID;
        build(hint);world.put(point(hint,1,hint.y(),1),"wall");
        var obstruction=scan(hint);
        assert obstruction.shape().equals(hint)&&obstruction.result().status()==INVALID;
        assert obstruction.result().issues().stream().anyMatch(i->i.error()==Inspection.Error.OBSTRUCTED);
        build(hint);world.put(point(hint,hint.x(),hint.y(),3),"wall");
        assert scan(hint).shape().equals(hint);
        System.out.println("PASS: cuboids x4, resize, bounds, adjacency, unknown, hints, limits; max reads="+max);
    }
}
