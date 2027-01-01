package su.tactics.multiblocks.client;
import java.util.*;
import net.minecraft.core.BlockPos;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Inspection.Result;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.Block;

final class Materials {
    record Row(int total,int placed){
        int shortage(int inventory){return Math.max(0,total-placed-inventory);}
    }
    static <T> void add(Map<T,Row> rows,T item,boolean placed){
        var old=rows.getOrDefault(item,new Row(0,0));
        rows.put(item,new Row(old.total+1,old.placed+(placed?1:0)));
    }
    // A budgeting example only. Never pass these occupied positions to Pick Block.
    static Map<BlockPos,Option> replacements(Result report,Map<BlockPos,Option> choices,Map<String,Integer> deficits){
        var budget=new HashMap<BlockPos,Option>();
        for(var pair:deficits.entrySet()){
            int need=pair.getValue();
            // Prefer a blocked position over removing an accepted part.
            for(boolean occupied:new boolean[]{false,true}){
                for(var d:report.details()){
                    if(need<=0) break;
                    if((d.match()!=null)!=occupied || budget.containsKey(d.pos()) || choices.containsKey(d.pos())) continue;
                    var o=d.cell().option(pair.getKey());
                    if(o!=null && d.match()!=o){budget.put(d.pos(),o);need--;}
                }
            }
        }
        return budget;
    }

    static int held(Block block){
        var player=Minecraft.getInstance().player;
        if(player==null) return 0;
        var item=block.asItem();
        int n=0;
        for(var s:player.getInventory().items) if(s.is(item)) n+=s.getCount();
        var off=player.getOffhandItem();
        return n+(off.is(item)?off.getCount():0);
    }
}
