package tsu.geology.mod;

import java.util.*;
import java.util.function.IntFunction;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import su.tactics.multiblocks.api.*;
import su.tactics.multiblocks.api.Blueprint.*;

/** The wellhead owns both the bore log and the orientation of the removable tower. */
final class RigLayout {
    static final List<String> IDS=List.of("rb_well","rb_foot","rb_console","rb_receiver","rb_mast","rb_drive");
    private static Blueprint layout;
    static Direction front(BlockState state){return state.getValue(HORIZONTAL_FACING);}
    static BlockPos anchor(BlockPos panel,Direction f,int offset){return panel.relative(f,-offset);}
    private static Option oriented(String role,Block block){
        return new Option(role,f->block.defaultBlockState().setValue(HORIZONTAL_FACING,f),
            (s,f)->s.is(block)&&front(s)==f);
    }
    static void install(Item hammer){
        layout=create(Rig::part);
        Multiblocks.register(new Multiblocks.Entry(layout,Rig.part(0),RigLayout::front,Rig.part(2),
            stack->stack.is(hammer),level->level.dimension()==Level.OVERWORLD));
    }
    static Blueprint create(IntFunction<Block> b){
        var cells=new ArrayList<Cell>();var p=BlockPos.ZERO;
        cells.add(Cell.support("ground",p.below()));
        cells.add(Cell.part("well",p,oriented("well",b.apply(0))));
        cells.add(Cell.part("west",p.south().west(),Option.block("foot",b.apply(1))));
        cells.add(Cell.part("east",p.south().east(),Option.block("foot",b.apply(1))));
        cells.add(Cell.part("console",p.north(),oriented("console",b.apply(2))));
        cells.add(Cell.part("receiver",p.south(),oriented("receiver",b.apply(3))));
        for(int i=1;i<=2;i++)cells.add(Cell.part("mast_"+i,p.above(i),oriented("mast",b.apply(4))));
        cells.add(Cell.part("drive",p.above(3),Option.block("drive",b.apply(5))));
        return new Blueprint(ResourceLocation.fromNamespaceAndPath("tsugeology","rb1"),p,cells,List.of());
    }
    static int inspect(ServerLevel level,BlockPos well){
        if(level.dimension()!=Level.OVERWORLD||layout==null)return 1;
        var state=level.getBlockState(well);
        if(!state.is(Rig.part(0)))return 1;
        var result=Inspection.inspect(level,layout,well,front(state),Inspection.Availability.LOADED,false);
        if(result.status()==Inspection.Status.UNLOADED)return 1;
        if(result.status()==Inspection.Status.VALID)return 0;
        if(result.issue("ground").isPresent())return 2;
        if(result.issue("east").isPresent()||result.issue("west").isPresent())return 3;
        if(result.issue("console").isPresent())return 4;
        if(result.issue("receiver").isPresent())return 5;
        if(result.issue("drive").isPresent())return 6;
        return 7;
    }
}
