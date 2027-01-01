package tsu.geology.mod;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import su.tactics.multiblocks.api.Blueprint;
import su.tactics.multiblocks.api.Blueprint.Cell;
import su.tactics.multiblocks.api.Blueprint.Option;
import su.tactics.multiblocks.api.Inspection;
import su.tactics.multiblocks.api.Multiblocks;

/** One shared GS-1 layout. Part indices follow GS.register; no horizontal facing property. */
final class StationLayout {
    private static final Direction FRONT=Direction.SOUTH;
    private static final List<String> METHODS=List.of("MAG","EM","GR");
    private static Blueprint layout;

    static void install(Item hammer){
        IntFunction<Block> block=i->GS.parts.get(i).get();
        layout=create(block);
        Multiblocks.register(new Multiblocks.Entry(layout,block.apply(1),s->FRONT,block.apply(2),
            stack->stack.is(hammer),level->level.dimension()==Level.OVERWORLD));
    }
    static Blueprint create(IntFunction<Block> block){
        var cells=new ArrayList<Cell>();
        var base=BlockPos.ZERO;
        cells.add(Cell.support("floor",base.below()));
        cells.add(Cell.part("shaker",base,Option.block("shaker",block.apply(1))));
        var frame=Option.block("frame",block.apply(0));
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)if(x!=0||z!=0)
            cells.add(Cell.part("frame_"+x+"_"+z,new BlockPos(x,0,z),frame));
        cells.add(Cell.part("console",base.above(),Option.block("console",block.apply(2))));
        var sensors=new Option[METHODS.size()];
        for(int i=0;i<sensors.length;i++)sensors[i]=Option.block(METHODS.get(i),block.apply(3+i));
        cells.add(Cell.part("sensor",base.above(2),sensors));
        cells.add(Cell.part("mast",base.above(3),Option.block("mast",block.apply(6))));
        return new Blueprint(ResourceLocation.fromNamespaceAndPath("tsugeology","gs1"),base,cells,List.of());
    }
    static Inspection.Result inspect(ServerLevel level,BlockPos console){
        return Inspection.inspect(level,layout,console.below(),FRONT,Inspection.Availability.LOADED,false);
    }
    static int fault(Inspection.Result result){
        if(result.status()==Inspection.Status.UNLOADED)return 1; // pause, never disassemble
        if(result.status()==Inspection.Status.VALID)return 0;
        if(result.issue("shaker").isPresent())return 2;
        if(result.issues().stream().anyMatch(i->i.key()!=null&&i.key().startsWith("frame_")))return 4;
        if(result.issue("sensor").isPresent())return 6;
        if(result.issue("mast").isPresent())return 5;
        if(result.issue("floor").isPresent())return 3;
        return 1; // stale controller, no valid machine to operate
    }
    static int method(Inspection.Result result){
        for(int i=0;i<METHODS.size();i++)if(!result.positions(METHODS.get(i)).isEmpty())return i;
        throw new IllegalStateException("Valid GS-1 without a sensor");
    }
}
