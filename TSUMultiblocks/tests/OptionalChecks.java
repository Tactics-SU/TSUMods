package su.tactics.multiblocks.api;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Features.*;
import su.tactics.multiblocks.api.Inspection.*;

/** Synthetic 4³ shell, five anchor positions and every interior occupancy mask. */
final class OptionalChecks extends Checks {
    static void runAll(){
        for(int[] xy:new int[][]{{1,0},{1,1},{1,2},{2,1},{2,2}}) new OptionalChecks().check(xy[0],xy[1]);
        System.out.println("PASS: optional slots, 5 anchors x 4 fronts x 256 masks, mixed, blocked, preview, EMI, export");
    }
    void check(int ax,int ay){
        var cells=new ArrayList<Cell>();var inside=new ArrayList<Cell>();var keys=new HashSet<String>();
        var a=opt("a");var b=opt("b");var air=Option.air("empty");
        for(int y=0;y<4;y++) for(int z=0;z<4;z++) for(int x=0;x<4;x++){
            var p=new BlockPos(x,y,z);String k="k"+x+y+z;
            if(x>0&&x<3&&y>0&&y<3&&z>0&&z<3){
                var c=x==1&&y==1&&z==2?Cell.part(k,p,a,b,air):Cell.part(k,p,air,a,b);
                keys.add(k);inside.add(c);cells.add(c);
            }else cells.add(Cell.part(k,p,opt(x==0&&y==0&&z==0?"b":"shell"))); // same role outside group
        }
        var plan=new Blueprint(ResourceLocation.parse("test:slots_"+ax+ay),new BlockPos(ax,ay,0),cells,List.of());
        var roles=Set.of("a","b");
        ExactChecks.reject(()->Multiblocks.register(ExactChecks.entry(plan)));
        ExactChecks.reject(()->run(plan));
        ExactChecks.reject(()->Features.register(ExactChecks.entry(plan),new Profile("bad",List.of(),List.of(),null,null)));
        Features.register(ExactChecks.entry(plan),new Profile("slots",List.of(Rule.count("missing",keys,roles,1,8),
            Rule.exclusive("mixed",keys,roles)),List.of(),null,null));
        var group=OptionalParts.groups(plan).getFirst();
        assert group.cells().getFirst().key().equals("k112");
        su.tactics.multiblocks.client.EmiSnapshotChecks.slots(plan);
        for(var face:Direction.Plane.HORIZONTAL){
            front=face;fill(plan);
            for(int mask=0;mask<256;mask++){
                int n=Integer.bitCount(mask);
                for(int i=0;i<8;i++) world.put(plan.world(at,face,inside.get(i)),(mask&(1<<i))==0?"air":"a");
                var report=run(plan);
                assert report.status()==(n==0?Status.INVALID:Status.VALID);
                assert report.positions("a").size()==n && report.positions("empty").size()==8-n;
                var details=new HashMap<String,Detail>();var selection=new HashMap<String,String>();
                for(var d:report.details()){details.put(d.cell().key(),d);selection.put(d.cell().key(),d.match().role());}
                var hint=group.hint(details,o->o==b);
                var input=new ExactBlueprint.Selection(plan.id(),null,selection);
                if(n==0){
                    assert hint.need()==1 && hint.candidates().size()==8 && hint.role().equals("b");
                    assert report.issues().getFirst().role().equals("missing");
                    ExactChecks.reject(()->ExactBlueprint.resolve(input));
                }else{
                    assert hint.need()==0 && hint.candidates().isEmpty();
                    for(var t:ExactBlueprint.resolve(input).layout(face)){
                        if(world.get(at.offset(t.offset())).equals("air")) assert t.kind()==Kind.AIR&&t.choice()==null&&t.model().isEmpty();
                        else assert t.kind()==Kind.PART && t.choice().role().equals(world.get(at.offset(t.offset())));
                    }
                }
            }
            var first=plan.world(at,face,inside.getFirst());world.put(first,"b");
            var mixed=run(plan);assert mixed.status()==Status.INVALID && mixed.issues().getFirst().role().equals("mixed");
            var map=new HashMap<String,String>();for(var d:mixed.details())map.put(d.cell().key(),d.match().role());
            ExactChecks.reject(()->ExactBlueprint.resolve(new ExactBlueprint.Selection(plan.id(),null,map)));
            world.remove(at);world.put(plan.world(at,face,inside.getLast()),"stone");
            var obstacles=run(plan);assert obstacles.issues().stream().anyMatch(i->i.error()==Inspection.Error.OBSTRUCTED);
            assert obstacles.issues().stream().anyMatch(i->"mixed".equals(i.role()));
            assert Suggestions.choose(plan,obstacles,d->true,o->false).keySet().equals(Set.of(at));
            offline=first;assert run(plan).status()==Status.UNLOADED;offline=null;
            for(var c:inside) world.put(plan.world(at,face,c),"stone");
            var blocked=run(plan);
            assert blocked.issues().stream().filter(i->i.error()==Inspection.Error.OBSTRUCTED).count()==8;
            var details=new HashMap<String,Detail>();
            for(var d:blocked.details()) details.put(d.cell().key(),d);
            var hint=group.hint(details,o->false);
            assert hint.need()==1 && hint.role().equals("a") && hint.candidates().isEmpty();
        }
    }
}
