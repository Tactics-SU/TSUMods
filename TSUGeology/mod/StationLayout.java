package tsu.geology.mod;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;

final class StationLayout {
    static Map<BlockPos,Integer> offsets(int method){
        var parts=new LinkedHashMap<BlockPos,Integer>();
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)parts.put(new BlockPos(x,-1,z),x==0&&z==0?1:0);
        parts.put(BlockPos.ZERO.above(),method==3?7:3+method);
        parts.put(BlockPos.ZERO.above(2),6);return parts;
    }
    static void parts(BlockPos root,BlockState controller,Map<BlockPos,BlockState> all){
        offsets(controller.getValue(FieldMachine.KIND)-1).forEach((offset,index)->{
            var state=GS.parts.get(index).get().defaultBlockState();
            if(index==6)state=state.setValue(LIT,controller.getValue(LIT));
            all.put(root.offset(offset),state);
        });
    }
    static int inspect(ServerLevel level,BlockPos root){
        var state=level.getBlockState(root);int kind=state.getOptionalValue(FieldMachine.KIND).orElse(0);
        if(kind<1||kind>4)return 1;
        if(!FieldMachine.ground(level,root,kind))return 3;
        for(var e:FieldMachine.cells(root,state).entrySet()){
            if(!level.hasChunkAt(e.getKey()))return 1;
            if(!FieldMachine.matches(level.getBlockState(e.getKey()),e.getValue()))return 4;
        }
        return 0;
    }
}
