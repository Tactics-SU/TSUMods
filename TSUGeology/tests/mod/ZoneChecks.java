package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import tsu.geology.mod.api.*;
import static tsu.geology.mod.MapChecks.check;
import static tsu.geology.mod.api.ExcavationPlan.Status.*;

final class ZoneChecks {
    static int priority(ExcavationPlan plan,int x,int y,int z){
        int p=0;
        for(var zone:plan.zones()){
            var a=zone.min();var b=zone.max();
            if(x>=a.getX()&&x<=b.getX()&&y>=a.getY()&&y<=b.getY()&&z>=a.getZ()&&z<=b.getZ())p=Math.max(p,zone.priority());
        }
        return p;
    }
    static CoreSample core(Bore bore,BlockPos collar,long time){return CoreCodec.decode(CoreCodec.encode(bore,collar,time)).orElseThrow();}
    static ExcavationPlan plan(FieldStore store,List<CompoundTag> instruments,CoreSample... cores){
        var survey=new ExcavationSurvey(()->store);
        for(var gp:instruments)survey.instrument(gp);
        for(var c:cores)survey.core(c);
        return survey.finish();
    }
    private static void negativeGeometry(){
        // Independent per-voxel oracle for the subtraction of observed lines, including
        // edge columns, multiple holes in a row, partial coverage and lost intervals.
        var survey=new ExcavationSurvey(()->null);var src=new CompoundTag();byte[] raw=Scan.blank();raw[528]=-5;
        src.putUUID("gpStation",UUID.randomUUID());src.putLong("gpBase",new BlockPos(-64,64,-64).asLong());src.putByteArray("gpSheet",raw);
        survey.instrument(src);
        var rng=new Random(76);var excluded=new HashSet<BlockPos>();
        for(int i=0;i<32;i++){
            int x=i<4?-16:i<8?16:rng.nextInt(33)-16,z=i%2==0?16:i%3==0?-16:rng.nextInt(33)-16;
            var b=new Bore();for(int y=59;y>=39;y--){boolean lost=rng.nextInt(4)==0;b.samples.add(lost?Bore.LOST:Bore.ROCK);if(!lost)excluded.add(new BlockPos(x,y,z));}
            survey.core(core(b,new BlockPos(x,59,z),1));
        }
        var actual=survey.finish();check(actual.status()==OK);
        for(int x=-17;x<=17;x++)for(int z=-17;z<=17;z++)for(int y=31;y<=56;y++){
            boolean expected=Math.abs(x)<=16&&Math.abs(z)<=16&&y>=32&&y<=55&&!excluded.contains(new BlockPos(x,y,z));
            check(priority(actual,x,y,z)==(expected?1:0));
        }
    }
    static void run(){
        check(plan(null,List.of()).status()==EMPTY&&plan(null,List.of(new CompoundTag())).status()==EMPTY);
        var store=new FieldStore(new CompoundTag());var gp=new CompoundTag();
        var b=new Bore();b.samples.add(Bore.ROCK);var at=new BlockPos(-11,1,7);var shallow=core(b,at,2);
        b.samples.addAll(List.of("+Fe","+Fe","+Fe",Bore.ROCK));var box=CoreCodec.encode(b,at,4);
        var deep=CoreCodec.decode(box).orElseThrow();check(store.recordCore(gp,box)==1);
        check(plan(null,List.of(gp),deep).status()==UNAVAILABLE);
        var a=plan(store,List.of(gp,gp.copy()),shallow,deep);
        check(a.equals(plan(null,List.of(),deep,shallow))&&a.zones().size()==1);
        check(a.zones().getFirst().equals(new ExcavationZone(new BlockPos(-11,-2,7),new BlockPos(-11,0,7),3)));
        var conflict=new CoreSample(deep.sample(),deep.well(),at,8,false,deep.intervals());
        check(plan(null,List.of(),deep,conflict).status()==UNAVAILABLE);
        var other=new Bore();other.samples.addAll(b.samples);var east=core(other,at.east(8),10);
        var hole=new Bore();hole.samples.addAll(List.of(Bore.ROCK,Bore.LOST));var miss=core(hole,at.east(4).below(),12);
        var bridge=plan(null,List.of(),deep,east,miss);
        check(priority(bridge,-7,0,7)==0&&priority(bridge,-7,-1,7)==2&&priority(bridge,-7,-2,7)==2);
        check(priority(bridge,-8,0,7)==2&&priority(bridge,-11,0,7)==3&&priority(bridge,-3,0,7)==3);
        check(plan(null,List.of(),deep,core(other,at.east(65),1)).zones().size()==2);
        other.samples.replaceAll(v->v.equals("+Fe")?"+Cu":v);
        check(plan(null,List.of(),deep,core(other,at.east(6),1)).zones().size()==2);
        int cell=528;var source=UUID.randomUUID();long base=new BlockPos(-64,64,-64).asLong();
        var data=Scan.blank();data[cell]=55;var fine=Detail.blank();fine[Detail.node(cell,12)]=55;fine[Detail.node(cell,13)]=78;
        var g=new CompoundTag();check(store.copy(g,source,base,data,9));var old=g.copy();
        check(store.update(g,source,base,data,fine,10)!=null);var before=g.copy();var prev=store.save(new CompoundTag(),null).copy();
        var refined=plan(store,List.of(g,old,g.copy()));check(refined.equals(plan(store,List.of(old,g))));
        check(g.equals(before)&&prev.equals(store.save(new CompoundTag(),null)));
        check(priority(refined,32,55,0)==1&&priority(refined,0,55,0)==0&&priority(refined,32,56,0)==0);
        check(priority(plan(store,List.of(old)),0,55,0)==1);
        var zero=Scan.blank();zero[cell]=0;var blank=new CompoundTag();check(store.copy(blank,source,base,zero,12));
        check(plan(store,List.of(blank,old)).status()==EMPTY);
        var bad=g.copy();bad.getList("gpArchive",10).getCompound(0).putUUID("ref",UUID.randomUUID());
        check(plan(store,List.of(g,bad),deep).status()==UNAVAILABLE);
        var missingFine=prev.copy();missingFine.remove("d:"+g.getList("gpArchive",10).getCompound(0).getUUID("ref"));
        check(plan(new FieldStore(missingFine),List.of(g),deep).status()==UNAVAILABLE);
        var badCore=gp.copy();badCore.getList("gpCores",10).getCompound(0).putUUID("sample",UUID.randomUUID());
        check(plan(store,List.of(g,badCore),deep).status()==UNAVAILABLE);
        var invalid=new CompoundTag();invalid.putInt("gpVersion",2);check(plan(store,List.of(invalid),deep).status()==UNAVAILABLE);
        invalid=new CompoundTag();invalid.putString("gpCores","wrong");check(plan(store,List.of(invalid)).status()==UNAVAILABLE);
        var signed=Detail.blank();signed[Detail.node(cell,12)]=0;signed[Detail.node(cell,13)]=-23;
        var probe=new ZoneEstimate();probe.observe(BlockPos.of(base),data,signed);
        var neg=probe.plan(List.of());check(priority(neg,0,50,0)==0&&priority(neg,32,50,0)==1&&data[cell]==55);
        negativeGeometry();
        System.out.println("Zones PASS: source scope, legacy, deepest, order, locked snapshots, corruption, signed, fine, zero, bridges, exclusion oracle");
    }
}
