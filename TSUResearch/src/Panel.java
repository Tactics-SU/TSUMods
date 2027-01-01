package su.tactics.research;

import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;

/** Legacy 0.6.0 faceplate: retain existing placements and stacks, no longer crafted. */
final class Panel extends Block {
    static final IntegerProperty FIELD=IntegerProperty.create("field",0,3);
    Panel() {
        super(Properties.of().strength(1).noOcclusion());
        registerDefaultState(defaultBlockState().setValue(HORIZONTAL_FACING,Direction.NORTH).setValue(FIELD,0));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(HORIZONTAL_FACING,FIELD); }
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext ctx) {
        return switch(state.getValue(HORIZONTAL_FACING)) {
            case NORTH -> box(1,1,14,15,15,16);
            case SOUTH -> box(1,1,0,15,15,2);
            case EAST -> box(0,1,1,2,15,15);
            default -> box(14,1,1,16,15,15);
        };
    }
    private static boolean fits(BlockState back,Direction front) {
        return back.getBlock() instanceof Controller && back.getValue(HORIZONTAL_FACING)==front;
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        var front=ctx.getClickedFace();
        return front.getAxis().isHorizontal() && fits(ctx.getLevel().getBlockState(ctx.getClickedPos().relative(front.getOpposite())),front)
            ? defaultBlockState().setValue(HORIZONTAL_FACING,front) : null;
    }
    @Override protected void onPlace(BlockState state,Level level,BlockPos pos,BlockState old,boolean moving) {
        if(!level.isClientSide && !old.is(this)) level.scheduleTick(pos,this,1);
    }
    private static Laboratory.Mechanical machine(ServerLevel level,BlockPos pos,BlockState state) {
        Direction front=state.getValue(HORIZONTAL_FACING);
        var be=Links.loaded(level,pos.relative(front.getOpposite()));
        return be instanceof Laboratory.Mechanical m && !m.isRemoved() && fits(m.getBlockState(),front)?m:null;
    }
    @Override protected void tick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random) {
        var m=machine(level,pos,state);
        int field=m==null?0:m.display.field();
        if(state.getValue(FIELD)!=field) level.setBlock(pos,state.setValue(FIELD,field),UPDATE_CLIENTS);
        level.scheduleTick(pos,this,5);
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        if(player instanceof ServerPlayer p) {
            var m=machine(p.serverLevel(),pos,state);
            if(m!=null && m.stillValid(p)) p.openMenu(m);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
