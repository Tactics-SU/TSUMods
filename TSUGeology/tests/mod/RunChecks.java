package tsu.geology.mod;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import static tsu.geology.mod.MapChecks.check;
class RunChecks {
    static void run(){
        var cfg=FieldTuning.parse(new Properties());var store=new FieldStore(new CompoundTag());var item=new CompoundTag();
        var model=new DeepModel(42,-64,"minecraft:overworld",new DeepModel.Mask(Set.of()),Craftoria.families,(x,z)->64);
        var k=new FieldKernel(model,true);int count=0;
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
            var saved=store.survey(item,count,ref);check(Arrays.equals(a.values,RunSheet.load(saved).values));
            check(store.survey(item,count,UUID.randomUUID())==null);saved.putInt("step",0);check(RunSheet.load(saved)==null);count++;
        }
        System.out.println("Survey v2 PASS: "+count+" sheets, resume, sectors, power and archive");
    }
}
