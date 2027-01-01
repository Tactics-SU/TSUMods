package su.tactics.engineering;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import su.tactics.engineering.api.FixedLayout.Origin;
import su.tactics.multiblocks.api.Blueprint;
import su.tactics.multiblocks.api.Inspection;
import su.tactics.multiblocks.api.Suggestions;

public class FixedPatternTest {
    private static Blueprint pattern(boolean volume,int max) {
        // Count and rotate actual Blueprint cells before any level or block registry exists.
        return FixedPattern.template(ResourceLocation.parse("test:layout"),
            () -> {throw new AssertionError("eager anchor lookup");},
            volume ? () -> {throw new AssertionError("eager module lookup");} : null,max,Origin.LEGACY);
    }

    // Exercise the common client's real choice algorithm without a graphics context.
    // 'built' is an already matched report, not a local replacement for inspect().
    private static Map<BlockPos,Blueprint.Option> preview(Blueprint plan, Map<BlockPos,String> built) {
        var roles=new HashMap<String,List<BlockPos>>();
        var details=new ArrayList<Inspection.Detail>();
        for(var c:plan.cells()){
            String role=built.get(c.at());
            var match=role==null ? null : c.option(role);
            if(role!=null) {
                assert match!=null;
                roles.computeIfAbsent(role,r->new ArrayList<>()).add(c.at());
            }
            details.add(new Inspection.Detail(c,c.at(),null,match));
        }
        var result=new Inspection.Result(Inspection.Status.INVALID,List.of(),roles,details);
        return Suggestions.choose(plan,result,d->true,o->false);
    }

    private static void projection(Blueprint plan){
        var empty=preview(plan,Map.of());
        assert empty.size()==57;
        assert empty.values().stream().filter(o->o.role().equals("port")).count()==2;
        assert empty.values().stream().filter(o->o.role().equals("glass")).count()==16;
        var moved=new BlockPos(0,2,2);
        var former=new BlockPos(0,0,1);
        var remaining=preview(plan,Map.of(moved,"port",former,"casing"));
        assert remaining.size()==55 && !remaining.containsKey(moved) && !remaining.containsKey(former);
        assert remaining.values().stream().noneMatch(o->o.role().equals("port"));
        var last=preview(plan,Map.of(former,"casing",new BlockPos(3,0,1),"casing"));
        assert last.values().stream().filter(o->o.role().equals("port")).count()==1;
    }

    private static void flexible(){
        var names=List.of("legacy","lower_left","lower_right","upper_left","upper_right");
        for(var mode:Origin.values()){
            assert mode.getSerializedName().equals(names.get(mode.ordinal()));
            if(mode==Origin.LEGACY)continue;
            for(int max=1;max<=4;max++){
                var plan=FixedPattern.template(ResourceLocation.parse("test:layout"),()->null,()->null,max,mode);
                int x=mode==Origin.LOWER_LEFT || mode==Origin.UPPER_LEFT?1:2;
                int y=mode==Origin.LOWER_LEFT || mode==Origin.LOWER_RIGHT?1:2;
                assert plan.origin().equals(new BlockPos(x,y,0));
                assert plan.cells().size()==64;
                assert plan.limits().equals(List.of(new Blueprint.Limit("drive",1,1),
                    new Blueprint.Limit("port",1,max),new Blueprint.Limit("data",0,1)));
                int sites=0;
                for(var cell:plan.cells()){
                    var p=cell.at();
                    boolean pivot=plan.origin().equals(p);
                    long middle=java.util.stream.IntStream.of(p.getX(),p.getY(),p.getZ()).filter(v->v==1||v==2).count();
                    if(middle==2)sites++;
                    assert (cell.option("controller")!=null)==pivot;
                    assert (cell.option("drive")!=null)==(middle==2&&!pivot);
                    assert (cell.option("port")!=null)==(middle==2&&!pivot);
                    assert (cell.option("data")!=null)==(middle==2&&p.getY()==3);
                    for(var front:Direction.Plane.HORIZONTAL){
                        var anchor=new BlockPos(-16,70,15);
                        assert plan.world(anchor,front,cell).equals(anchor.above(p.getY()-y)
                            .relative(front.getCounterClockWise(),p.getX()-x).relative(front,-p.getZ()));
                    }
                }
                assert sites==24;
                var empty=preview(plan,Map.of());
                assert empty.size()==57 && empty.values().stream().filter(o->o.role().equals("drive")).count()==1;
                assert empty.values().stream().filter(o->o.role().equals("port")).count()==Math.min(max,2);
                var moved=preview(plan,Map.of(new BlockPos(2,3,2),"drive",new BlockPos(1,0,1),"port",
                    new BlockPos(1,3,2),"data"));
                assert moved.size()==54 && moved.values().stream().noneMatch(o->List.of("drive","port","data").contains(o.role()));
            }
        }
    }

    public static void main(String[] args) {
        flexible();
        projection(pattern(true,4));
        for(boolean volume : List.of(false,true)) for(int max=1;max<=4;max++) {
            var schema=pattern(volume,max);
            var cells=schema.cells();
            assert cells.stream().filter(c->c.option("data")!=null).count()==(volume?1:0);
            if(volume)assert cells.get(49).option("data")!=null;
            assert cells.size()==(volume ? 64 : 16);
            assert schema.limits().equals(List.of(new Blueprint.Limit("port",1,max)));
            assert cells.get(1).option("controller")!=null && cells.get(13).option("drive")!=null;
            assert cells.stream().filter(c->c.option("port")!=null).count()==(volume ? 22 : 6);
            assert cells.stream().filter(c->c.option("glass")!=null).count()==(volume ? 16 : 0);
            assert cells.stream().filter(c->!c.choices().isEmpty() && c.choices().getFirst().role().equals("port")).count()==Math.min(max,2);
            assert cells.stream().filter(c->c.kind()==Blueprint.Kind.AIR).count()==(volume ? 7 : 0);
            if(volume) assert cells.get(25).option("module")!=null;
            for(int i=0;i<cells.size();i++){
                var p=cells.get(i).at();
                assert i==16*p.getY()+4*p.getZ()+p.getX();
            }
            var origin=new BlockPos(-16,70,15);
            for(var front:Direction.Plane.HORIZONTAL){
                assert schema.world(origin,front,cells.get(1)).equals(origin);
                assert schema.world(origin,front,cells.get(13)).equals(origin.relative(front,-3));
                assert schema.world(origin,front,cells.get(0)).equals(origin.relative(front.getClockWise()));
                if(volume)assert schema.world(origin,front,cells.get(25)).equals(origin.above().relative(front,-2));
            }
        }
        for(var c:pattern(true,4).cells()){
            var p=c.at();
            String roles=c.kind()==Blueprint.Kind.AIR ? "air" :
                c.choices().stream().map(Blueprint.Option::role).collect(Collectors.joining(","));
            System.out.printf("CELL %d %d %d %s%n",p.getX(),p.getY(),p.getZ(),roles);
        }
    }
}
