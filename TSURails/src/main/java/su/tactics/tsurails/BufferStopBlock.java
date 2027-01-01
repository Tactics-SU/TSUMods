package su.tactics.tsurails;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import com.mojang.serialization.MapCodec;

/** FACING points toward the approaching cart. Place on the block after the last rail. */
public class BufferStopBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<BufferStopBlock> CODEC = simpleCodec(BufferStopBlock::new);

    // NORTH model elements: base, two supports, beam and two face plates.
    private static final VoxelShape NORTH_SHAPE = Shapes.or(
            box(1, 0, 1, 15, 3, 15),
            box(2, 3, 3, 5, 10, 14),
            box(11, 3, 3, 14, 10, 14),
            box(0, 8, 1, 16, 13, 5),
            box(2, 9, 0, 5, 12, 1),
            box(11, 9, 0, 14, 12, 1));
    private static final VoxelShape EAST_SHAPE = turnClockwise(NORTH_SHAPE);
    private static final VoxelShape SOUTH_SHAPE = turnClockwise(EAST_SHAPE);
    private static final VoxelShape WEST_SHAPE = turnClockwise(SOUTH_SHAPE);

    private static VoxelShape turnClockwise(VoxelShape shape) {
        VoxelShape result = Shapes.empty();
        for (var bounds : shape.toAabbs()) {
            // Clockwise around the block center, matching positive blockstate y.
            result = Shapes.or(result, Shapes.box(1 - bounds.maxZ, bounds.minY, bounds.minX,
                    1 - bounds.minZ, bounds.maxY, bounds.maxX));
        }
        return result;
    }

    @Override public MapCodec<BufferStopBlock> codec() { return CODEC; }
    public BufferStopBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case NORTH -> NORTH_SHAPE;
            case EAST -> EAST_SHAPE;
            case SOUTH -> SOUTH_SHAPE;
            case WEST -> WEST_SHAPE;
            default -> throw new IllegalStateException("Rail buffer must face horizontally");
        };
    }
    @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }
    @Override protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (!level.isClientSide && entity instanceof AbstractMinecart cart) brake(cart,state.getValue(FACING));
    }
    public static void brake(AbstractMinecart cart, Direction facing) {
        Vec3 v=cart.getDeltaMovement();
        double dot=v.x*facing.getStepX()+v.z*facing.getStepZ();
        if(dot < 0) { cart.setDeltaMovement(0,v.y,0); cart.hurtMarked=true; }
    }
}
