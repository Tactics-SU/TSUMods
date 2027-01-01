package consumer;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import tsu.geology.mod.api.ExcavationPlan;
import tsu.geology.mod.api.ExcavationZone;

/** Compiled in isolation against the finished jar. The caller checks hut access first. */
public final class ExcavationClient {
    public static List<ExcavationZone> replace(ServerPlayer player,List<ItemStack> presented,List<ExcavationZone> current){
        var result=ExcavationPlan.estimate(player,presented);
        return switch(result.status()){
            case OK -> result.zones().size()<=1024?result.zones():current;
            case EMPTY, UNAVAILABLE -> current;
        };
    }
    static void require(boolean value){if(!value)throw new AssertionError();}
    static void reject(Runnable op){try{op.run();throw new AssertionError();}catch(IllegalArgumentException expected){}}
    public static void main(String[] args){
        var p=new BlockPos.MutableBlockPos(10,-32,7);
        var line=new ExcavationZone(p,p.above(2),1);p.set(20,50,80);
        var point=new ExcavationZone(line.min(),line.min(),3);
        var input=new ArrayList<>(List.of(line,point));
        var snapshot=new ExcavationPlan(ExcavationPlan.Status.OK,input);input.clear();
        require(snapshot.zones().size()==2&&line.min().equals(new BlockPos(10,-32,7))&&line.max().getY()-line.min().getY()+1==3);
        try{snapshot.zones().clear();throw new AssertionError();}catch(UnsupportedOperationException expected){}
        reject(()->new ExcavationZone(line.max(),line.min(),1));
        reject(()->new ExcavationZone(BlockPos.ZERO,BlockPos.ZERO.above(320),1));
        reject(()->new ExcavationZone(BlockPos.ZERO.below(65),BlockPos.ZERO,1));
        reject(()->new ExcavationPlan(ExcavationPlan.Status.EMPTY,List.of(point)));
        reject(()->new ExcavationPlan(ExcavationPlan.Status.UNAVAILABLE,List.of(point)));
        reject(()->new ExcavationPlan(ExcavationPlan.Status.OK,List.of()));
        require(replace(null,List.of(),snapshot.zones())==snapshot.zones());
        System.out.println("ExcavationClient PASS: isolated consumer JAR, immutable, bounds, statuses and unavailable context");
    }
}
