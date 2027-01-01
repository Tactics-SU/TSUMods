package su.tactics.multiblocks.api;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import static su.tactics.multiblocks.api.Blueprint.*;
import static su.tactics.multiblocks.api.Inspection.*;
import static su.tactics.multiblocks.api.Inspection.Status.*;

public class Checks implements Inspection.Source {
    final Map<BlockPos,String> world=new HashMap<>();
    String current;
    BlockPos offline;
    Direction shaft;
    public BlockState getBlockState(BlockPos p){
        current=world.getOrDefault(p,"air");
        unavailable=p.equals(offline);
        return null;
    }
    boolean unavailable;
    public boolean unavailable(){return unavailable;}
    public boolean air(BlockState s){return current.equals("air");}
    public boolean sturdy(BlockState s,BlockPos p){return current.equals("solid");}
    Option opt(String role){
        return new Option(role,f->null,(s,f)->current.equals(role)&&(!role.equals("D")||shaft==f.getOpposite()));
    }
    ResourceLocation id=ResourceLocation.fromNamespaceAndPath("test","assembly");
    BlockPos at=new BlockPos(15,70,15);
    Direction front=Direction.SOUTH;
    Result run(Blueprint b){return Inspection.scan(this,b,at,front,true);}
    void fill(Blueprint b){
        world.clear();
        for(var c:b.cells()) if(c.kind()==Kind.PART)
            world.put(b.world(at,front,c),c.choices().getFirst().role());
    }
    void linked(){
        var ids=List.of("short","tall");
        assert Features.resolve(ids,x->false,null,x->true).isEmpty();
        assert Features.resolve(ids,x->false,null,x->false).isEmpty();
        assert Features.resolve(ids,x->false,"short",x->true).orElseThrow().equals("short");
        assert Features.resolve(ids,x->x.equals("tall"),"short",x->true).orElseThrow().equals("tall");
        assert Features.resolve(ids,x->true,"short",x->true).isEmpty();
        var group=Set.of("a","b");
        var b=new Blueprint(id.withSuffix("_linked"),BlockPos.ZERO,List.of(
            Cell.part("a",BlockPos.ZERO,opt("oak"),opt("birch")),
            Cell.part("b",BlockPos.ZERO.above(),opt("oak"),opt("birch"))),List.of());
        Features.register(new Multiblocks.Entry(b,null,s->Direction.SOUTH,null,s->false,l->true),
            new Features.Profile("test",List.of(Features.Rule.same("same",group)),
                List.of(new Features.Port("oak","port",()->null,Features.Flow.OUT,Direction::getOpposite)),null,null));
        for(var f:Direction.Plane.HORIZONTAL) assert Features.of(b).port("oak").face().apply(f)==f.getOpposite();
        var mixed=Map.of("a","oak","b","birch");
        assert !Features.Rule.exclusive("ex",Set.of("oak","birch")).accepts().test(mixed);
        assert Features.Rule.count("cnt",group,Set.of("oak","birch"),2,2).accepts().test(mixed);
        assert !Features.Rule.count("cnt",Set.of("b"),Set.of("oak"),1,1).accepts().test(mixed);
        assert Features.complete(b,mixed,Map.of()).isEmpty();
        assert !Features.valid(b,Map.of("a","oak"));
        assert !Features.valid(b,Map.of("a","junk","b","junk"));
        assert Features.valid(b,Map.of("a","birch","b","birch"));
        assert Features.complete(b,Map.of("b","birch"),Map.of("a","oak")).orElseThrow().get("a").equals("birch");
        fill(b);assert run(b).status()==VALID;
        world.put(at.above(),"birch");
        assert run(b).issues().getFirst().error()==Inspection.Error.RULE;
        assert Inspection.scan(this,b,at,front,false).status()==INVALID;
        offline=at;assert run(b).status()==UNLOADED;offline=null;
        world.remove(at);
        assert Suggestions.choose(b,run(b),d->true,o->false).get(at).role().equals("birch");
        System.out.println("PASS: layouts, rules, partial repair, ports");
    }
    void gs(){
        var cells=new ArrayList<Cell>();
        for(int x=-1;x<=1;x++) for(int z=-1;z<=1;z++)
            cells.add(Cell.part(x+":"+z,new BlockPos(x,0,z),opt(x==0&&z==0?"V":"frame")));
        cells.add(Cell.support("floor",BlockPos.ZERO.below()));
        cells.add(Cell.part("C",BlockPos.ZERO.above(),opt("C")));
        cells.add(Cell.part("sensor",BlockPos.ZERO.above(2),opt("MAG"),opt("EM"),opt("GR")));
        cells.add(Cell.part("T",BlockPos.ZERO.above(3),opt("T")));
        var b=new Blueprint(id,BlockPos.ZERO,cells,List.of());
        fill(b);
        assert run(b).issue("floor").isPresent();
        world.put(at.below(),"solid");
        for(String s:List.of("MAG","EM","GR")){
            world.put(at.above(2),s);
            var r=run(b);
            assert r.status()==VALID&&r.positions(s).equals(List.of(at.above(2)))&&r.positions("frame").size()==8;
        }
        world.remove(at.above(2));
        world.remove(at.east());
        assert run(b).issue("sensor").isPresent()&&run(b).issues().size()==2;
        offline=at.above(3);
        assert run(b).status()==UNLOADED&&run(b).roles().isEmpty();
        offline=null;
        Multiblocks.register(new Multiblocks.Entry(b,null,s->Direction.SOUTH,null,s->false,l->true));
        assert Multiblocks.entries().iterator().next().plan()==b;
        try{new Blueprint(id,BlockPos.ZERO,List.of(cells.getFirst(),cells.getFirst()),List.of());throw new AssertionError();}
        catch(IllegalArgumentException expected){}
    }
    void ik(boolean flat){
        var cells=new ArrayList<Cell>();
        for(int y=0;y<(flat?1:4);y++) for(int z=0;z<4;z++) for(int x=0;x<4;x++){
            var p=new BlockPos(x,y,z);
            var key=p.toShortString();
            boolean side=(x==0||x==3)^(z==0||z==3);
            if(y==0&&x==1&&(z==0||z==3)) cells.add(Cell.part(key,p,opt(z==0?"C":"D")));
            else if(y>0&&y<3&&x>0&&x<3&&z>0&&z<3)
                cells.add(x==1&&y==1&&z==2?Cell.part(key,p,opt("M")):Cell.air(key,p));
            else if(side&&y<3){
                boolean port=y==0&&z==2&&(!flat||x==0);
                cells.add(port?Cell.part(key,p,opt("P"),opt("#")):y==0?
                    Cell.part(key,p,opt("#"),opt("P")):Cell.part(key,p,opt("G"),opt("#"),opt("P")));
            } else cells.add(Cell.part(key,p,opt("#")));
        }
        var b=new Blueprint(id,new BlockPos(1,0,0),cells,List.of(new Limit("P",1,flat?1:4)));
        assert cells.stream().filter(c->c.option("P")!=null).count()==(flat?6:22);
        for(front=Direction.SOUTH;;front=front.getClockWise()){
            shaft=front.getOpposite();
            var points=AssemblyFeedback.points(b,at,front);
            assert points.size()==(flat?16:24) && new HashSet<>(points).size()==points.size();
            fill(b);
            for(var p:points) assert !world.containsKey(BlockPos.containing(p));
            var r=run(b);
            assert r.status()==VALID&&r.positions("D").equals(List.of(at.relative(shaft,3)));
            assert r.positions("G").size()==(flat?0:16)&&r.positions("#").size()==(flat?13:36);
            if(front==Direction.SOUTH) assert world.get(at.west().north(2)).equals("P");
            var compact=Inspection.scan(this,b,at,front,false);
            assert compact.details().isEmpty()&&compact.roles().equals(r.roles());
            shaft=front;
            assert run(b).status()==INVALID;
            shaft=front.getOpposite();
            for(var d:r.details()) if(d.cell().kind()==Kind.AIR){
                world.put(d.pos(),"M");assert run(b).issues().getFirst().error()==Inspection.Error.OBSTRUCTED;
                world.remove(d.pos());
            }
            if(!flat){
                var module=at.above().relative(shaft,2);
                assert world.remove(module).equals("M")&&run(b).status()==INVALID;
                world.put(module,"M");
            }
            world.replaceAll((p,s)->s.equals("P")||s.equals("G")?"#":s);
            assert run(b).issues().getFirst().pos()==null;
            var ports=r.details().stream().filter(d->d.cell().option("P")!=null).toList();
            su.tactics.multiblocks.client.CameraChecks.checkSwap(run(b));
            var alternate=ports.getFirst().pos();
            world.remove(alternate);
            var hints=Suggestions.choose(b,run(b),d->true,o->false);
            assert hints.size()==1 && hints.get(alternate).role().equals("P");
            world.put(alternate,"P");
            var preset=ports.stream().filter(d->d.cell().choices().getFirst().role().equals("P")).findFirst().orElseThrow().pos();
            world.remove(preset);
            assert Suggestions.choose(b,run(b),d->true,o->false).get(preset).role().equals("#");
            world.put(preset,"#");
            for(int i=0;i<(flat?2:5);i++){
                world.put(ports.get(i).pos(),"P");
                var check=run(b);
                assert check.status()==(i<(flat?1:4)?VALID:INVALID);
                if(check.status()==INVALID) assert check.issues().getFirst().pos().equals(ports.get(i).pos());
            }
            if(front==Direction.EAST) break;
        }
    }
    public static void main(String[] args){
        su.tactics.multiblocks.client.CameraChecks.run();
        FeedbackChecks.run();
        new CuboidChecks().check();
        var t=new Checks();t.gs();t.ik(false);t.ik(true);t.linked();
        ExactChecks.run();
        OptionalChecks.runAll();
        System.out.println("PASS: GS, IK volume + flat x 4, diagnostics, compact, availability, roles");
    }
}
