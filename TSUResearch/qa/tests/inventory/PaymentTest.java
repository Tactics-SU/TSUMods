package su.tactics.research;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.*;

// Execute the shipped Work and Progress bytecode with a five-slot ledger, no game registry.
public final class PaymentTest {
    public static void main(String[] args) throws Exception {
        var paper=new Item("paper");
        var dust=new Item("redstone");
        var kit=new Item("kit");
        var stacks=new ItemStack[]{new ItemStack(paper,1),new ItemStack(kit,1),
            new ItemStack(paper,1),new ItemStack(dust,1),new ItemStack(paper,0)};
        int[] debits={0};
        var input=(Container)java.lang.reflect.Proxy.newProxyInstance(PaymentTest.class.getClassLoader(),
            new Class<?>[]{Container.class},(proxy,method,params)->switch(method.getName()) {
                case "getContainerSize" -> stacks.length;
                case "getItem" -> stacks[(int)params[0]];
                case "countItem" -> Arrays.stream(stacks).filter(s->s.is((Item)params[0])).mapToInt(ItemStack::getCount).sum();
                case "setChanged" -> { debits[0]++; yield null; }
                default -> throw new AssertionError(method);
            });
        var id=ResourceLocation.parse("demo:trial");
        var registry=Map.of(ResourceLocation.parse("minecraft:paper"),paper,
            ResourceLocation.parse("minecraft:redstone"),dust,ResourceLocation.parse("tsuresearch:mechanical_pack"),kit);
        var trial=com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(java.nio.file.Path.of(args[0])))
            .getAsJsonObject().getAsJsonArray("parts").get(0).getAsJsonObject().getAsJsonObject("cost");
        var price=Rules.cost(trial,registry::get);
        var k=ResourceLocation.parse("demo:kit");
        assert price.options().getFirst().id().equals(k);
        var old=com.google.gson.JsonParser.parseString(
            "{\"cycles\":1,\"ticks_per_cycle\":40,\"packs\":{\"minecraft:paper\":1}}").getAsJsonObject();
        assert !Rules.cost(old,registry::get).staged();
        for(String defect:List.of("work","processing","empty","duplicate","price","slots","unknown")) {
            var bad=trial.deepCopy();
            var options=bad.getAsJsonArray("options");
            var first=options.get(0).getAsJsonObject();
            switch(defect) {
                case "work" -> bad.addProperty("work",1);
                case "processing" -> bad.getAsJsonObject("stages").addProperty("processing",0);
                case "empty" -> bad.add("options",new com.google.gson.JsonArray());
                case "duplicate" -> options.add(first.deepCopy());
                case "price" -> first.add("packs",new com.google.gson.JsonObject());
                case "slots" -> first.getAsJsonObject("packs").addProperty("minecraft:paper",577);
                case "unknown" -> first.getAsJsonObject("packs").addProperty("test:unregistered",1);
            }
            try { Rules.cost(bad,registry::get); throw new AssertionError(defect); }
            catch(IllegalArgumentException expected) {}
        }
        var modified=trial.deepCopy();
        modified.getAsJsonArray("options").get(0).getAsJsonObject().getAsJsonObject("packs")
            .addProperty("tsuresearch:mechanical_pack",2);
        assert !Rules.cost(modified,registry::get).options().getFirst().signature()
            .equals(price.options().getFirst().signature());
        System.out.println("PASS demo:trial cost parser, legacy, changed signature, seven invalid prices");
        var field=Rules.MECHANICS;
        var part=new Rules.Part(id,field,true,Map.of(),price);
        var index=Rules.class.getDeclaredField("index");
        index.setAccessible(true);
        index.set(null,new Rules.Index(Map.of(id,new Rules.Tech(List.of(),List.of(part))),Map.of()));
        var state=new Progress();
        var owner=UUID.randomUUID();
        assert state.enqueue(owner,id);
        assert Work.preview(state,new CompoundTag(),owner,Work.select(state,owner,field,Rules.RC1),input)
            .option().id().equals(ResourceLocation.parse("demo:raw"));
        state.grant(owner,ResourceLocation.parse("demo:forming"));
        var timer=new CompoundTag();
        for(int i=0;i<8;i++) assert Work.modular(state,timer,owner,input,field,d->d);
        assert timer.getString("option").equals(k.toString()) && debits[0]==0;
        var saved=timer.copy();
        assert !Work.modular(state,timer,owner,input,field,d->{ stacks[1]=new ItemStack(kit,0);return d; });
        assert !Work.modular(state,timer,owner,input,field,d->{assert d==0; return 0;});
        assert timer.equals(saved) && state.completed(owner,id)==0 && debits[0]==0;
        stacks[1]=new ItemStack(kit,1);
        assert Work.modular(state,timer,owner,input,field,d->d);
        assert input.countItem(kit)==0 && input.countItem(paper)==2 && input.countItem(dust)==1;
        assert state.completed(owner,id)==1 && debits[0]==1;
        stacks[2]=new ItemStack(paper,0);
        assert Work.cycle(state,timer,owner,input,field,Rules.RC1,n->{assert n==0;return 0;})==0;
        stacks[4]=new ItemStack(paper,1);
        assert Work.cycle(state,timer,owner,input,field,Rules.RC1,n->n)==4;
        stacks[1]=new ItemStack(kit,1);
        assert Work.cycle(state,timer,owner,input,field,Rules.RC1,n->n)==5;
        assert Work.cycle(state,timer,owner,input,field,Rules.RC1,n->n)==3;
        assert input.countItem(kit)==1 && input.countItem(paper)==0 && input.countItem(dust)==0;
        assert state.has(owner,id) && debits[0]==2;
        assert !Work.modular(state,timer,owner,input,field,d->1) && debits[0]==2;
        System.out.println("PASS payment (test stacks): kit lost during pulse, pause, reselect, split raw, no substitution or double debit");
    }
}
