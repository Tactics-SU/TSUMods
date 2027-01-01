package su.tactics.multiblocks.api;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Cuboids.*;
import su.tactics.multiblocks.api.ExactBlueprint.*;

/** No game bootstrap: the fixture uses role identities instead of registered blocks. */
final class ExactChecks {
    static Option part(String role){return new Option(role,f->null,(s,f)->true);}
    static Multiblocks.Entry entry(Blueprint b){
        return new Multiblocks.Entry(b,null,s->Direction.SOUTH,null,s->false,l->true);
    }
    static void reject(Runnable op){
        try{op.run();throw new AssertionError("Accepted invalid selection");}
        catch(IllegalArgumentException expected){}
    }
    static void run(){
        var fixed=ResourceLocation.parse("test:exact_fixed");
        var a=part("a");var b=part("b");
        var base=new BlockPos(2,1,1);
        var overlap=Cell.part("overlap",base,a,b);
        assert new Tile(overlap,BlockPos.ZERO,Direction.NORTH,a).matchesChoice(null);
        assert !new Tile(overlap,BlockPos.ZERO,Direction.NORTH,b).matchesChoice(null);
        var plan=new Blueprint(fixed,base,List.of(Cell.part("c",base,a,b),
            Cell.part("p",base.offset(2,1,3),a,b),Cell.support("foot",base.below())),List.of());
        Features.register(entry(plan),new Features.Profile("fixed",List.of(
            Features.Rule.same("same",Set.of("c","p"))),List.of(),null,null));
        var roles=new HashMap<>(Map.of("c","b","p","b"));
        var selected=new Selection(fixed,null,roles);
        roles.clear();
        var exact=ExactBlueprint.resolve(selected);
        assert exact.size().equals(new BlockPos(3,3,4));
        var expected=Map.of(Direction.SOUTH,new BlockPos(2,1,-3),Direction.NORTH,new BlockPos(-2,1,3),
            Direction.WEST,new BlockPos(3,1,2),Direction.EAST,new BlockPos(-3,1,-2));
        expected.forEach((front,pos)->{
            var tiles=exact.layout(front);
            assert tiles.size()==3; // no implicit AIR in the gaps
            assert tiles.stream().anyMatch(t->t.kind()==Kind.SUPPORT&&t.offset().equals(BlockPos.ZERO.below())&&t.model().isEmpty());
            assert tiles.stream().anyMatch(t->t.key().equals("p")&&t.offset().equals(pos)&&t.front()==front&&t.choice()==b);
        });
        reject(()->exact.layout(Direction.UP));
        reject(()->ExactBlueprint.resolve(new Selection(fixed,null,Map.of("c","a","p","b"))));
        reject(()->ExactBlueprint.resolve(new Selection(fixed,null,Map.of("c","a"))));
        reject(()->ExactBlueprint.resolve(new Selection(fixed,null,Map.of("c","a","p","a","foot","a"))));
        reject(()->ExactBlueprint.resolve(new Selection(fixed,null,Map.of("c","x","p","x"))));
        var id=ResourceLocation.parse("test:exact_camera");
        reject(()->ExactBlueprint.resolve(new Selection(id,null,Map.of())));
        var axis=new Axis(4,16,1);
        var glass=part("glass");var port=part("port");
        var family=new Family(id,axis,axis,axis,s->true,s->false,s->false,(s,p,r)->{
            String key=p.toShortString();
            return switch(r){
                case CONTROLLER -> Cell.part("anchor",p,part("controller"));
                case INSIDE -> Cell.air(key,p);
                case CORNER,EDGE -> Cell.part(key,p,part("iron"));
                default -> p.equals(new BlockPos(1,1,s.depth()-1))?Cell.part(key,p,port,glass):Cell.part(key,p,glass,port);
            };
        },s->List.of(new Limit("port",1,1)));
        Cuboids.register(family,entry(family.initial()),new Features.Profile("test",List.of(),List.of(),null,null));
        su.tactics.multiblocks.client.EmiSnapshotChecks.run(family);
        var small=new Shape(6,5,8,2,2);
        reject(()->ExactBlueprint.resolve(new Selection(fixed,small,selected.roles())));
        reject(()->ExactBlueprint.resolve(new Selection(id,null,Map.of())));
        reject(()->ExactBlueprint.resolve(new Selection(id,new Shape(17,5,8,1,1),Map.of())));
        for(var shape:List.of(small,new Shape(16,16,16,14,14))){
            var choices=new HashMap<Cell,Option>();
            for(var c:family.plan(shape).cells()) if(c.kind()==Kind.PART) choices.put(c,c.choices().getFirst());
            var old=choices.keySet().stream().filter(c->choices.get(c)==port).findFirst().orElseThrow();
            choices.put(old,glass);
            reject(()->ExactBlueprint.capture(id,shape,choices));
            var moved=choices.keySet().stream().filter(c->c.at().equals(new BlockPos(2,1,shape.depth()-1))).findFirst().orElseThrow();
            choices.put(moved,port);
            Source preview=()->ExactBlueprint.capture(id,shape,choices);
            var snap=preview.snapshot();
            choices.put(old,port);
            reject(()->preview.snapshot());
            choices.clear();
            var restored=ExactBlueprint.resolve(snap.selection());
            assert restored.origin().equals(shape.origin());
            for(var front:Direction.Plane.HORIZONTAL){
                var tiles=restored.layout(front);
                assert tiles.size()==(shape==small?240:4096);
                assert tiles.stream().filter(t->t.kind()==Kind.AIR&&t.model().isEmpty()).count()==(shape==small?72:2744);
                assert tiles.stream().filter(t->t.choice()==port).count()==1;
                assert tiles.stream().anyMatch(t->t.key().equals(moved.key())&&t.choice()==port);
                assert tiles.stream().anyMatch(t->t.key().equals("anchor")&&t.offset().equals(BlockPos.ZERO));
            }
        }
        System.out.println("PASS: exact fixed + 6x5x8 + 16^3 x4, sparse, roles, port move, tampering");
    }
}
