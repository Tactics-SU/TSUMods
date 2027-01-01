package su.tactics.tsurails;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.entity.vehicle.AbstractMinecart;

/** Flat arrow. No slopes: the placement direction is authoritative for shape and graph. */
public interface OneWay {
    DirectionProperty ARROW=BlockStateProperties.HORIZONTAL_FACING;
    static RailShape axis(Direction d){return d.getAxis()==Direction.Axis.X?RailShape.EAST_WEST:RailShape.NORTH_SOUTH;}
    static boolean allows(BlockState s,Direction travel){return !(s.getBlock() instanceof OneWay)||s.getValue(ARROW)==travel;}
    class Plain extends RailBlock implements OneWay {
        Plain(Properties p){super(p);registerDefaultState(defaultBlockState().setValue(ARROW,Direction.NORTH));}
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState>b){super.createBlockStateDefinition(b);b.add(ARROW);}
        @Override public BlockState getStateForPlacement(BlockPlaceContext c){Direction d=c.getHorizontalDirection();return super.getStateForPlacement(c).setValue(ARROW,d).setValue(SHAPE,axis(d));}
        @Override public RailShape getRailDirection(BlockState s,BlockGetter w,BlockPos p,AbstractMinecart c){return axis(s.getValue(ARROW));}
        @Override public boolean isFlexibleRail(BlockState s,BlockGetter w,BlockPos p){return false;}
        @Override protected BlockState updateDir(Level w,BlockPos p,BlockState s,boolean force){return s;}
        @Override protected BlockState rotate(BlockState s,Rotation r){Direction d=r.rotate(s.getValue(ARROW));return s.setValue(ARROW,d).setValue(SHAPE,axis(d));}
        @Override protected BlockState mirror(BlockState s,Mirror m){return rotate(s,m.getRotation(s.getValue(ARROW)));}
    }
    class Boost extends PoweredRailBlock implements OneWay {
        Boost(Properties p){super(p,true);registerDefaultState(defaultBlockState().setValue(ARROW,Direction.NORTH));}
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState>b){super.createBlockStateDefinition(b);b.add(ARROW);}
        @Override public BlockState getStateForPlacement(BlockPlaceContext c){Direction d=c.getHorizontalDirection();return super.getStateForPlacement(c).setValue(ARROW,d).setValue(SHAPE,axis(d));}
        @Override public RailShape getRailDirection(BlockState s,BlockGetter w,BlockPos p,AbstractMinecart c){return axis(s.getValue(ARROW));}
        @Override protected BlockState updateDir(Level w,BlockPos p,BlockState s,boolean force){return s;}
        @Override protected BlockState rotate(BlockState s,Rotation r){Direction d=r.rotate(s.getValue(ARROW));return s.setValue(ARROW,d).setValue(SHAPE,axis(d));}
        @Override protected BlockState mirror(BlockState s,Mirror m){return rotate(s,m.getRotation(s.getValue(ARROW)));}
    }
}
