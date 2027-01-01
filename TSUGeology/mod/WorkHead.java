package tsu.geology.mod;

import java.util.function.Supplier;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Pilot rates, not a balance contract. One successful solid cut = one wear unit. */
enum WorkHead {
    ROTOR("rkk_wheel",8192,80,2,3), BUCKET("rkk_bucket",4096,48,1,6);
    final String id;
    final int life,fe,soft,rock;
    Supplier<Item> item;
    WorkHead(String id,int life,int fe,int soft,int rock){this.id=id;this.life=life;this.fe=fe;this.soft=soft;this.rock=rock;}
    static void register(DeferredRegister.Items items){
        for(var h:values())h.item=items.register(h.id,()->new Item(new Item.Properties().durability(h.life)));
    }
    static WorkHead of(ItemStack s){
        if(!s.isEmpty())for(var h:values())if(s.is(h.item.get()))return h;
        return null;
    }
    int ticks(float hardness){return hardness<1?soft:hardness<=3?rock:rock*2;}
    boolean funded(int energy,boolean creative){return creative||energy>=fe;}
    int afterCut(int energy,boolean creative){return creative?energy:energy-fe;}
    int wear(int damage,boolean creative){return creative?damage:damage+1;}
    Item pick(){return this==ROTOR?Items.DIAMOND_PICKAXE:Items.IRON_PICKAXE;}
}
