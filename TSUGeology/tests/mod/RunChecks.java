package tsu.geology.mod;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import static tsu.geology.mod.MapChecks.check;
class RunChecks {
    static void run(){
        var cfg=FieldTuning.parse(new Properties());var store=new FieldStore(new CompoundTag());var item=new CompoundTag();
        var model=new DeepModel(42,-64,"minecraft:overworld",new DeepModel.Mask(Set.of()),Craftoria.families,(x,z)->64);
        var k=new FieldKernel(model,true);int count=0;
        for(boolean local:new boolean[]{false,true}){
            var sheet=new RunSheet(cfg,1,local);int full=sheet.order.length,seconds=sheet.duration;
            int spent=0;
            for(int pct:new int[]{25,50,100}){
                sheet.radiusNext();sheet=RunSheet.load(sheet.save());check(sheet.percent==pct&&sheet.radius()==(local?256:1536)*pct/100);
                check(sheet.duration==Math.round((double)seconds*sheet.order.length/full));
                int prior=sheet.count();check(prior==sheet.cursor);sheet.run=true;
                while(sheet.run){if(sheet.step(k,0,0))spent++;k.tick(2000);}
                check(sheet.count()==sheet.order.length&&sheet.count()>prior);
            }
            check(Math.abs(spent-seconds)<=2);
        }
        for(int m=0;m<4;m++)for(boolean local:new boolean[]{false,true})for(int sector=0;sector<4;sector++){
            var a=new RunSheet(cfg,m,local);a.select(sector,1);a.run=true;int ticks=0,fe=0;
            check(!a.work(cfg,0));
            for(int i=0;a.run;i++){
                check(i<100000);int cost=a.cost(cfg);if(a.step(k,-256,0)){fe+=cost;ticks++;}k.tick(2000);
                if(i==77){a.cancel();a=RunSheet.load(a.save());check(a!=null&&a.run);}
            }
            check(ticks==a.duration&&fe==ticks*cfg.methods().get(m).fePerTick());
            check(a.count()==a.order.length&&a.ticks()==0);
            var d=store.capture(item,a,0,50);check(d.added()==a.count());check(store.capture(item,a,0,51).added()==0);
            var ref=item.getList(FieldStore.RUNS,10).getCompound(count).getUUID("ref");
            var saved=store.survey(item,count,ref);var restored=RunSheet.load(saved);
            check(Arrays.equals(a.values,restored.values)&&Arrays.equals(a.raw,restored.raw));
            var prefs=new CompoundTag();check(DisplayScale.read(prefs).equals(DisplayScale.DEFAULT));
            var tuned=DisplayScale.DEFAULT.next(false,-1).next(true,1);tuned.save(prefs);check(DisplayScale.read(prefs).equals(tuned));
            for(int i:a.order)if(local)check(tuned.value(restored,i)==a.values[i]);
            saved.remove("raw");var previous=RunSheet.load(saved);for(int i:a.order)check(tuned.value(previous,i)==a.values[i]);
            check(store.survey(item,count,UUID.randomUUID())==null);saved.putInt("step",0);check(RunSheet.load(saved)==null);count++;
        }
        System.out.println("Survey v2 PASS: "+count+" sheets, resume, sectors, power and archive");
    }
}
