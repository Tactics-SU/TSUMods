package su.tactics.research;

import java.util.*;
import su.tactics.engineering.api.FixedLayout.Origin;
import static su.tactics.research.Selection.Signal.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.CompoundTag;

public final class CoreTest {
    private static void staged(java.lang.reflect.Field index,java.lang.reflect.Method load,
            ResourceLocation a,ResourceLocation b,UUID team,UUID other) throws Exception {
        var kit=new Rules.Option(a,List.of(b),1,Map.of(),"kit-1");
        var raw=new Rules.Option(b,List.of(),4,Map.of(),"raw-1");
        var field=Rules.MECHANICS;
        var caps=Rules.RC1;
        var external=new Rules.Tech(List.of(),List.of());
        java.util.function.Function<List<Rules.Option>,Rules.Tech> tech=options->new Rules.Tech(List.of(),
            List.of(new Rules.Part(a,field,true,Map.of(),new Rules.Cost(2,5,3,options))));
        var standard=tech.apply(List.of(kit,raw));
        var defs=Map.of(a,standard,b,external);
        Rules.validate(defs);
        var loop=new Rules.Tech(List.of(a),new Rules.Cost(1,1,Map.of()),0);
        Rules.validate(Map.of(a,standard,b,loop)); // raw is a viable entry point
        for(var bad:List.of(Map.of(a,standard),Map.of(a,tech.apply(List.of(kit)),b,loop))) {
            try { Rules.validate(bad); throw new AssertionError("bad option dependency"); }
            catch(IllegalArgumentException expected) {}
        }
        var state=new Progress();
        index.set(null,new Rules.Index(Map.of(a,tech.apply(List.of(kit)),b,
            new Rules.Tech(List.of(),new Rules.Cost(1,1,Map.of()),0)),Map.of()));
        assert !state.enqueue(team,a) && state.enqueue(team,b) && state.enqueue(team,a);
        assert !state.remove(team,b);
        index.set(null,new Rules.Index(defs,Map.of()));
        assert state.remove(team,b);
        var tag=new CompoundTag();
        assert Work.cycle(state,tag,team,null,null,Map.of(),n->2)==2;
        assert tag.getInt("stage")==1 && tag.getString("option").equals(b.toString());
        assert state.grant(team,b);
        tag=tag.copy();
        state=(Progress)load.invoke(null,state.save(new CompoundTag(),null),null);
        var job=Work.select(state,team,field,caps);
        assert Work.preview(state,tag,team,job,null).option()==raw;
        assert Work.preview(state,tag,other,job,null).credit()==0;
        var changed=new Rules.Option(b,List.of(),3,Map.of(),"raw-2");
        index.set(null,new Rules.Index(Map.of(a,tech.apply(List.of(changed,kit)),b,external),Map.of()));
        assert Work.preview(state,tag,team,Work.select(state,team,field,caps),null).credit()==0;
        index.set(null,new Rules.Index(Map.of(a,tech.apply(List.of(raw,kit)),b,external),Map.of()));
        assert Work.cycle(state,tag,team,null,field,caps,n->n)==2;
        assert tag.getInt("stage")==2 && tag.getInt("elapsed")==0;
        index.set(null,new Rules.Index(defs,Map.of()));
        assert Work.preview(state,tag,team,Work.select(state,team,field,caps),null).option()==raw;
        var paused=tag.copy();
        assert !Work.modular(state,tag,team,null,field,n->0) && paused.equals(tag);
        var calls=new int[1];
        for(int i=0;i<3;i++) assert Work.modular(state,tag,team,null,field,n->4,()->{calls[0]++;return 10;});
        assert calls[0]==1 && tag.getInt("stage")==3 && tag.getInt("elapsed")==0;
        assert Math.abs(Work.fraction(tag)/(double)Work.UNIT-0.55)<1e-8;
        for(int i=0;i<3;i++) assert Work.modular(state,tag,team,null,field,n->4);
        assert state.completed(team,a)==1 && tag.getInt("stage")==1;
        assert tag.getString("option").equals(a.toString()) && Work.fraction(tag)>0;
        var rival=new CompoundTag();
        assert Work.cycle(state,rival,team,null,field,caps,n->n)==1;
        assert Work.cycle(state,rival,team,null,field,caps,n->n)==5;
        var winner=state;
        assert Work.cycle(state,rival,team,null,field,caps,n->{
            assert n==3;
            assert Work.cycle(winner,paused,team,null,field,caps,d->d)==5;
            assert Work.cycle(winner,paused,team,null,field,caps,d->d)==3;
            return n;
        })==0;
        assert state.has(team,a) && !state.has(other,a);
        System.out.println("PASS stages: FIFO alternatives, reload, restart, pause, N=4, network loss, reselect, final-cycle race");
    }

    public static void main(String[] args) throws Exception {
        var provider=new net.minecraft.world.SimpleMenuProvider((id,inv,user)->null,
            net.minecraft.network.chat.Component.literal("Research"));
        assert MenuTransition.from(null,provider)==provider;
        assert provider.shouldTriggerClientSideContainerClosingOnOpen();
        var transition=new MenuTransition(provider);
        assert !transition.shouldTriggerClientSideContainerClosingOnOpen();
        assert transition.getDisplayName()==provider.getDisplayName();
        System.out.println("PASS NeoForge initial open vs menu transition");
        for(var face:net.minecraft.core.Direction.Plane.HORIZONTAL) {
            float u=11f/32;
            float x=Display.x(face,0),z=Display.z(face,0);
            switch(face) {
                case NORTH -> { assert z<0 && x==.5f && Display.x(face,u)<x; }
                case SOUTH -> { assert z>1 && x==.5f && Display.x(face,u)>x; }
                case EAST -> { assert x>1 && z==.5f && Display.z(face,u)<z; }
                case WEST -> { assert x<0 && z==.5f && Display.z(face,u)>z; }
                default -> throw new AssertionError(face);
            }
        }
        var previous=Display.OFF;
        for(int state:new int[]{1,2}) for(int i=0;i<3;i++) {
            var next=Display.of(state,Rules.FIELDS.get(i));
            assert next.field()==i+1 && !next.equals(previous);
            assert next.packet().getAllKeys().equals(Set.of("camera","field"));
            assert Display.read(next.packet()).equals(next);
            assert Display.of(0,Rules.FIELDS.get(i)).equals(Display.OFF);
            previous=next;
        }
        var legacyCamera=new CompoundTag();
        legacyCamera.putByte("camera",(byte)1);
        assert Display.read(legacyCamera).equals(new Display(1,0));
        System.out.println("PASS controller N/E/S/W, idle/active field changes, incomplete, visual packet and legacy");
        var clicks=new TreeScreen.Clicks();
        clicks.press(1); assert clicks.release(1,100)==0;
        clicks.press(3); assert clicks.release(3,150)==0; // different card
        clicks.press(3); assert clicks.release(3,400)==0; // timeout
        clicks.press(3); assert clicks.release(3,480)==3;
        clicks.press(3); assert clicks.release(3,500)==0; // triple
        clicks.press(4); assert clicks.release(4,520)==0; // state changed
        clicks.press(4); clicks.cancel(); assert clicks.release(4,530)==0; // drag
        clicks.press(4); assert clicks.release(4,540)==0;
        clicks.press(4); assert clicks.release(4,550)==4;
        clicks.press(0); assert clicks.release(0,600)==0;
        clicks.press(1); assert clicks.release(2,610)==0;
        System.out.println("PASS card double click add/remove, timeout, drag, disabled, stale");
        for(var expected:Origin.values()) {
            assert Selection.resolve(expected,o->COMPLETE)==expected;
            assert Selection.resolve(expected,o->o==expected ? UNKNOWN : COMPLETE)==null;
            assert Selection.resolve(expected,o->NONE)==null;
            for(var current:Origin.values()) {
                assert Selection.resolve(current,o->o==expected ? CLUE : NONE)==expected;
                assert Selection.resolve(current,o->o==expected ? FRAME : CLUE)==expected;
                assert Selection.resolve(current,o->o==expected ? COMPLETE : FRAME)==expected;
                assert Selection.resolve(current,o->FRAME)==null;
                assert Selection.resolve(current,o->o==expected ? COMPLETE : CLUE)==expected;
                for(var other:Origin.values()) if(other!=expected) {
                    assert Selection.resolve(current,o->o==expected || o==other ? CLUE : NONE)==null;
                    assert Selection.resolve(current,o->o==expected ? CLUE : o==other ? UNKNOWN : NONE)==null;
                    if(current!=expected && current!=other)
                        assert Selection.resolve(current,o->o==expected || o==other ? COMPLETE : NONE)==null;
                }
            }
        }
        var changes=new Selection.Changes(64);
        var cells=new Object[64];
        Arrays.fill(cells,"case");
        cells[63]="air";
        assert !changes.sample(0,i->cells[i]);
        assert !changes.sample(5,i->cells[i]);
        cells[63]="case";
        assert !changes.sample(6,i->{ throw new AssertionError("early scan"); });
        assert changes.sample(10,i->cells[i]);
        assert Selection.resolve(Origin.LOWER_LEFT,o->o==Origin.LEGACY ? COMPLETE : NONE)==Origin.LEGACY;
        assert !changes.sample(15,i->cells[i]);
        assert !changes.sample(20,i->i==63 ? null : cells[i]);
        assert changes.unavailable && !changes.sample(25,i->cells[i]); // return alone is not construction
        cells[0]="glass";
        assert !changes.sample(30,i->i==63 ? null : cells[i]);
        assert changes.sample(35,i->cells[i]) && !changes.unavailable;
        assert !changes.sample(40,i->cells[i]);
        var deferred=new Selection.Changes(2);
        assert !deferred.sample(0,i->null) && deferred.sample(5,i->cells[i]);
        assert !deferred.sample(10,i->cells[i]);
        System.out.println("PASS layout frame/module clues, complete priority, ties, partial availability and recovery");
        var a = ResourceLocation.parse("test:a");
        var b = ResourceLocation.parse("test:b");
        var price = new Rules.Cost(2,20,Map.of());
        var first = new Rules.Tech(List.of(),price,0);
        var second = new Rules.Tech(List.of(a),price,0);
        for (var bad : List.of(Map.of(b,second),Map.of(a,second),
                Map.of(a,new Rules.Tech(List.of(b),price,0),b,second))) {
            try { Rules.validate(bad); throw new AssertionError("invalid graph"); }
            catch (IllegalArgumentException expected) {}
        }
        var good = Map.of(a,first,b,second);
        Rules.validate(good);
        var index = Rules.class.getDeclaredField("index");
        index.setAccessible(true);
        index.set(null,new Rules.Index(good,Map.of()));
        var p = new Progress();
        var one = UUID.randomUUID();
        var two = UUID.randomUUID();
        var tree=TreeModel.build(Rules.snapshot(),List.of());
        assert tree.nodes.size()==2 && tree.columns==2 && tree.height==1;
        assert tree.nodes.get(1).parents().equals(List.of(0));
        assert !tree.change(p,null,1) && !tree.change(p,one,-1) && !tree.change(p,one,0);
        assert !tree.change(p,one,Integer.MAX_VALUE) && !tree.change(p,one,3);
        assert tree.change(p,one,1) && !tree.change(p,one,1);
        assert tree.change(p,one,3) && !tree.change(p,one,2) && p.queue(two).isEmpty();
        p.advance(one,a,first.parts().getFirst());
        assert tree.change(p,one,4) && tree.change(p,one,2) && p.completed(one,a)==1;
        assert tree.change(p,one,1) && p.completed(one,a)==1;
        var orphan=ResourceLocation.parse("test:removed");
        var graph=TreeModel.build(new Rules.Index(Map.of(a,first,b,second,
            orphan,new Rules.Tech(List.of(a,b),List.of(
                new Rules.Part(a,a,false,Map.of(a,100000),price),new Rules.Part(b,b,true,Map.of(),price)))),Map.of()),List.of());
        assert graph.columns==3 && graph.nodes.get(2).parents().equals(List.of(0,1));
        var buffer=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            var root=graph.nodes.getFirst();
            var pack=new TreeModel.Pack(4051,123);
            var part=new TreeModel.Part(a,a,false,Map.of(a,70000),200000,123456,789,List.of(new TreeModel.Choice(a,List.of(b),7,List.of(pack))),0);
            graph.nodes.set(0,new TreeModel.Node(root.id(),root.parents(),List.of(part),0,0,2));
            graph.write(buffer);
            var copy=TreeModel.read(buffer);
            assert copy.nodes.getFirst().labLevel()==2 && copy.nodes.get(1).labLevel()==0;
            assert !buffer.isReadable() && graph.nodes.equals(copy.nodes) && copy.counters==4;
        } finally { buffer.release(); }
        assert TreeModel.build(new Rules.Index(Map.of(),Map.of()),List.of(a)).change(p,one,2);
        assert TreeModel.build(new Rules.Index(Map.of(),Map.of()),List.of()).nodes.isEmpty();
        Class.forName("su.tactics.research.TreeScreen",false,CoreTest.class.getClassLoader());
        System.out.println("PASS tree graph, snapshot codec, stale actions, ownership, queued dependencies, paid removal");
        p=new Progress();
        assert !p.enqueue(one,b);
        assert p.enqueue(one,a) && !p.enqueue(one,a) && p.enqueue(one,b);
        assert !p.remove(one,a) && p.queue(two).isEmpty();
        p.advance(one,a,first.parts().getFirst());
        var tag = p.save(new CompoundTag(),null);
        var load = Progress.class.getDeclaredMethod("load",CompoundTag.class,net.minecraft.core.HolderLookup.Provider.class);
        load.setAccessible(true);
        p = (Progress)load.invoke(null,tag,null);
        assert p.completed(one,a)==1 && p.active(one).equals(a) && p.queue(one).equals(List.of(a,b));
        p.advance(one,a,first.parts().getFirst());
        assert p.active(one).equals(b) && p.has(one,a) && !p.has(two,a);
        assert p.grant(one,b) && p.queue(one).isEmpty();
        tag = p.save(new CompoundTag(),null);
        tag.remove("research");
        p = (Progress)load.invoke(null,tag,null);
        assert p.has(one,a) && p.has(one,b) && !p.has(two,b);
        // Layout of an actual 0.2.0 paid entry: int below the tech ID, no part map.
        var old = new CompoundTag();
        var jobs = new CompoundTag();
        var team = new CompoundTag();
        var queue = new net.minecraft.nbt.ListTag();
        queue.add(net.minecraft.nbt.StringTag.valueOf("test:a"));
        var paid = new CompoundTag();
        paid.putInt("test:a",1);
        team.put("queue",queue);
        team.put("paid",paid);
        jobs.put(one.toString(),team);
        old.put("research",jobs);
        var registry=new Progress();
        var center=new Links.Node("world",net.minecraft.core.BlockPos.ZERO,UUID.randomUUID());
        var otherCenter=new Links.Node("world",center.pos(),UUID.randomUUID());
        var saved=Links.Node.read(center.save());
        assert saved.equals(center);
        assert RemoteAccess.check(center,saved,"world",center,one,one,true)==null;
        assert "unbound".equals(RemoteAccess.check(center,null,"world",center,one,one,true));
        assert "unbound".equals(RemoteAccess.check(center,otherCenter,"world",center,one,one,true));
        assert "dimension".equals(RemoteAccess.check(center,saved,"other",center,one,one,true));
        assert "offline".equals(RemoteAccess.check(center,saved,"world",null,one,one,true));
        assert "replaced".equals(RemoteAccess.check(center,saved,"world",otherCenter,one,one,true));
        assert "denied".equals(RemoteAccess.check(center,saved,"world",center,one,two,true));
        assert "denied".equals(RemoteAccess.check(center,saved,"world",center,null,null,true));
        assert "incomplete".equals(RemoteAccess.check(center,saved,"world",center,one,one,false));
        assert RemoteAccess.check(otherCenter,otherCenter,"world",otherCenter,two,two,true)==null;
        System.out.println("PASS remote node NBT, rebind, missing item, dimension, unload, replacement, ownership, structure");
        var lab=new Links.Node("world",center.pos().east(),UUID.randomUUID());
        var replacement=new Links.Node("world",lab.pos(),UUID.randomUUID());
        var link=new Links.Link(center,lab,UUID.randomUUID());
        assert registry.links.bind(link,1);
        assert !registry.links.bind(new Links.Link(otherCenter,lab,link.team()),2);
        assert !registry.links.bind(new Links.Link(center,replacement,link.team()),1);
        var restoredLinks=((Progress)load.invoke(null,registry.save(new CompoundTag(),null),null)).links;
        assert link.equals(restoredLinks.get(lab)) && restoredLinks.members(otherCenter).isEmpty();
        assert restoredLinks.get(replacement)==null && restoredLinks.members(center).size()==1;
        System.out.println("PASS registration, capacity, exclusive membership, replaced endpoints, NBT");
        var migrated = (Progress)load.invoke(null,old,null);
        assert migrated.completed(one,a)==1 && migrated.active(one).equals(a);
        var timer = new CompoundTag();
        timer.putUUID("owner",one);
        timer.putString("current","test:a");
        timer.putInt("elapsed",11);
        var resumed=Work.select(migrated,one,Rules.DEFAULT,Map.of());
        assert Work.elapsed(timer,one,resumed)==11 && Work.elapsed(timer,two,resumed)==0;
        assert Work.select(migrated,one,Rules.MECHANICS,Map.of()).equals(resumed);
        var specific = new Rules.Part(a,Rules.MECHANICS,false,Map.of(),price);
        assert specific.accepts(Rules.MECHANICS,Map.of()) && !specific.accepts(null,Map.of());
        assert !specific.accepts(Rules.DEFAULT,Map.of());
        var metal = new Rules.Part(a,a,false,Map.of(a,10),price);
        var electric = new Rules.Part(b,b,true,Map.of(),price);
        index.set(null,new Rules.Index(Map.of(b,new Rules.Tech(List.of(),List.of(metal,electric))),Map.of()));
        assert p.enqueue(two,b);
        assert Work.select(p,two,a,Map.of(a,9))==null;
        assert Work.select(p,two,a,Map.of(a,10)).part()==metal;
        p.advance(two,b,metal); p.advance(two,b,metal);
        p = (Progress)load.invoke(null,p.save(new CompoundTag(),null),null);
        assert !p.has(two,b) && Work.select(p,two,a,Map.of(a,10))==null;
        assert Work.select(p,two,null,Map.of()).part()==electric;
        p.advance(two,b,electric);
        assert !p.has(two,b);
        p.advance(two,b,electric);
        assert p.has(two,b) && p.queue(two).isEmpty();
        var json=new com.google.gson.JsonObject();
        assert Rules.technology(json,List.of()).labLevel()==0;
        for(String bad:List.of("0","-1","1.5","true","null","2147483648","\"2\"")) {
            json.add("lab_level",com.google.gson.JsonParser.parseString(bad));
            try { Rules.technology(json,List.of()); throw new AssertionError(bad); }
            catch(IllegalArgumentException expected) {}
        }
        json.addProperty("lab_level",2);
        int level=Rules.technology(json,List.of()).labLevel();
        assert level==2 && !new Rules.Tech(List.of(),List.of(specific),level).allows(Rules.RC1);
        assert new Rules.Tech(List.of(),List.of(specific),1).allows(Rules.RC1);
        var gated=new Rules.Tech(List.of(),List.of(metal,electric),level);
        index.set(null,new Rules.Index(Map.of(b,gated),Map.of()));
        var test=new Progress();
        assert test.enqueue(two,b);
        assert Work.select(test,two,a,Map.of(a,10))==null;
        assert Work.select(test,two,a,Map.of(a,10,Rules.LAB_LEVEL,1))==null;
        assert Work.select(test,two,a,Map.of(a,9,Rules.LAB_LEVEL,3))==null;
        for(int n:List.of(2,3))
            assert Work.select(test,two,a,Map.of(a,10,Rules.LAB_LEVEL,n)).part()==metal;
        assert Work.select(test,two,null,Map.of()).part()==electric;
        // No inventory or world is available: the denied cycle must not touch either.
        var partial=new CompoundTag();
        var caps=new HashMap<>(Map.of(a,10,Rules.LAB_LEVEL,2));
        assert Work.cycle(test,partial,two,null,a,caps,demand->demand-1)==19;
        var before=partial.copy();
        caps.put(Rules.LAB_LEVEL,1);
        var requests=new ArrayList<Integer>();
        assert Work.cycle(test,partial,two,null,a,caps,demand->{requests.add(demand);return demand;})==0;
        assert requests.equals(List.of(0)) && partial.equals(before);
        caps.put(Rules.LAB_LEVEL,2);
        assert Work.cycle(test,partial,two,null,a,caps,demand->{
            assert demand==1; caps.remove(Rules.LAB_LEVEL); return demand;
        })==0;
        assert partial.equals(before) && test.completed(two,b)==0;
        System.out.println("PASS denied cycle: zero demand, preserved partial timer, recheck before debit");
        System.out.println("PASS lab_level validation, absent/below/equal/above, limits and manual");
        var parallel = new Progress();
        assert parallel.enqueue(two,b);
        for (int i=0;i<2;i++) {
            parallel.advance(two,b,electric);
            assert !parallel.has(two,b);
            parallel.advance(two,b,metal);
        }
        assert parallel.has(two,b);
        System.out.println("PASS graph, queue, isolation, NBT restart, grant, legacy 0.1/0.2, fields, limits, independent parts");
        assert DeskScreen.inside(132,33) && DeskScreen.inside(293,55);
        assert !DeskScreen.inside(294,33) && !DeskScreen.inside(132,56);
        assert !DeskScreen.inside(131,33) && !DeskScreen.inside(132,32);
        String[][] cases={{"21.1.248","21.1.249","21.1.262","21.1.269"},
                          {"0.7.0","0.8.0","0.8.1","1.0.0"},{"0.6.0","0.7.0","0.7.1","1.0.0"}};
        for(var field:Rules.FIELDS) {
            var part=new Rules.Part(a,field,true,Map.of(),new Rules.Cost(40000,7,Map.of()));
            assert part.accepts(null,Map.of()) && Rules.supported(field,Map.of());
            for(var candidate:Rules.FIELDS) assert part.accepts(candidate,Rules.RC1)==candidate.equals(field);
            index.set(null,new Rules.Index(Map.of(a,new Rules.Tech(List.of(),List.of(part))),Map.of()));
            for(int count=1;count<=8;count++) {
                int n=count;
                var state=new Progress();
                assert state.enqueue(one,a);
                timer=new CompoundTag();
                for(int i=1;i<=10001;i++) {
                    if(i==194) {
                        var paused=timer.copy();
                        assert !Work.modular(state,timer,one,null,field,d->0);
                        assert paused.equals(timer);
                        timer=timer.copy();
                        state=(Progress)load.invoke(null,state.save(new CompoundTag(),null),null);
                    }
                    assert Work.modular(state,timer,one,null,field,d->{assert d==1;return n;});
                    double observed=7*state.completed(one,a)+timer.getInt("elapsed")+(double)Work.fraction(timer)/Work.UNIT;
                    assert Math.abs(observed-i*Math.sqrt(n))<0.000006 : observed;
                }
                assert state.enqueue(two,a);
                assert Work.modular(state,timer,two,null,field,d->n);
                assert timer.getInt("elapsed")==(int)Math.sqrt(n);
                assert Math.abs(timer.getInt("elapsed")+(double)Work.fraction(timer)/Work.UNIT-Math.sqrt(n))<1e-8;
            }
        }
        assert Service.bonus(List.of())==0;
        assert Service.bonus(List.of(Rules.MECHANICS,Rules.MECHANICS))==5;
        assert Service.bonus(Rules.FIELDS)==15;
        for(int percent:new int[]{5,10,15}) for(int count=1;count<=8;count++) {
            int n=count;
            var state=new Progress();
            assert state.enqueue(one,a);
            timer=new CompoundTag();
            var field=Rules.FIELDS.getLast();
            assert !Work.modular(state,timer,one,null,field,d->0,()->{throw new AssertionError();});
            for(int i=1;i<=2000;i++) {
                assert Work.modular(state,timer,one,null,field,d->n,()->percent);
                double observed=7*state.completed(one,a)+timer.getInt("elapsed")+(double)Work.fraction(timer)/Work.UNIT;
                assert Math.abs(observed-i*Math.sqrt(n)*(100+percent)/100)<0.000002;
            }
        }
        System.out.println("PASS distinct fields, zero pulse, 48000 boosted pulses");
        var shortPart=new Rules.Part(a,Rules.MECHANICS,false,Map.of(),new Rules.Cost(4,1,Map.of()));
        var shortTech=new Rules.Tech(List.of(),List.of(shortPart));
        index.set(null,new Rules.Index(Map.of(a,shortTech,b,shortTech),Map.of()));
        var shortRun=new Progress();
        assert shortRun.enqueue(one,a) && shortRun.enqueue(one,b);
        var shortTimer=new CompoundTag();
        assert !Work.modular(shortRun,shortTimer,one,null,Rules.ELECTRICS,d->{assert d==0;return 0;});
        assert Work.modular(shortRun,shortTimer,one,null,Rules.MECHANICS,d->8);
        assert shortRun.completed(one,a)==2 && Work.fraction(shortTimer)>0;
        assert Work.modular(shortRun,shortTimer,one,null,Rules.MECHANICS,d->8);
        assert shortRun.has(one,a) && shortRun.completed(one,b)==0 && Work.fraction(shortTimer)==0;
        System.out.println("PASS 3 fields x 8 counts x 10001 pulses, restarts, stop, owner, short cycles, no spill");
        staged(index,load,a,b,one,two);
        assert args.length==cases.length;
        for(int i=0;i<cases.length;i++) {
            var range=org.apache.maven.artifact.versioning.VersionRange.createFromVersionSpec(args[i]);
            for(int j=0;j<cases[i].length;j++)
                assert range.containsVersion(new org.apache.maven.artifact.versioning.DefaultArtifactVersion(cases[i][j]))==(j>0):cases[i][j];
        }
        System.out.println("PASS actual JAR dependency ranges "+Arrays.toString(args));
        System.out.println("PASS client class load and button boundaries (no rendering)");
    }
}
