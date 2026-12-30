package dk.trains;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;

final class Gauge extends Block implements EntityBlock {
    Gauge(Properties props) { super(props); }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        builder.add(Engine.BACK);
    }
    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(Engine.BACK,rotation.rotate(state.getValue(Engine.BACK)));
    }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
    @Override protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state,
            net.minecraft.world.level.Level level,BlockPos pos,net.minecraft.world.entity.player.Player player,
            net.minecraft.world.phys.BlockHitResult hit) {
        return Cargo.open(player,state,pos,null) ? net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide)
                : net.minecraft.world.InteractionResult.PASS;
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Meter(pos,state); }

    static final class Meter extends BlockEntity {
        Meter(BlockPos pos, BlockState state) { super(Trains.METER.get(),pos,state); }
    }
}
