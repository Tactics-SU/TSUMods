package tsu.geology.mod;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

final class RigLayout {
    static final List<String> IDS=List.of("rb_well","rb_foot","rb_console","rb_receiver","rb_mast","rb_drive");
    static Direction front(BlockState state){return state.getValue(HORIZONTAL_FACING);}
    static BlockPos anchor(BlockPos panel,Direction f,int offset){return panel.relative(f,-offset);}
    static Map<String,BlockPos> positions(BlockPos root,Direction f){
        var rear=root.relative(f.getOpposite());
        return Map.of("ground",root.below(),"well",root,"console",root.relative(f),"receiver",rear,
            "west",rear.relative(f.getClockWise()),"east",rear.relative(f.getCounterClockWise()),
            "mast_1",root.above(),"mast_2",root.above(2),"drive",root.above(3));
    }
    static void parts(BlockPos root,BlockState controller,Map<BlockPos,BlockState> all){
        var f=front(controller);var p=positions(root,f);
        for(String name:List.of("west","east","console","receiver","mast_1","mast_2","drive")){
            int i=switch(name){case "west","east"->1;case "console"->2;case "receiver"->3;case "drive"->5;default->4;};
            var state=Rig.part(i).defaultBlockState();if(state.hasProperty(HORIZONTAL_FACING))state=state.setValue(HORIZONTAL_FACING,f);
            all.put(p.get(name),state);
        }
    }
    static int inspect(ServerLevel level,BlockPos well){
        var state=level.getBlockState(well);
        if(level.dimension()!=Level.OVERWORLD||!state.is(Rig.part(0))||state.getValue(FieldMachine.KIND)!=5)return 1;
        if(!FieldMachine.ground(level,well,5))return 2;
        for(var e:FieldMachine.cells(well,state).entrySet()){
            if(!level.hasChunkAt(e.getKey()))return 1;
            if(level.getBlockState(e.getKey())!=e.getValue()){
                var b=e.getValue().getBlock();return b==Rig.part(1)?3:b==Rig.part(2)?4:b==Rig.part(3)?5:b==Rig.part(5)?6:7;
            }
        }
        return 0;
    }
}
