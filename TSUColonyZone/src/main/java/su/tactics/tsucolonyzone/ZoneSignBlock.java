package su.tactics.tsucolonyzone;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

abstract sealed class ZoneSignBlock extends MarkerBlock permits ZoneSignBlock.Standing, ZoneSignBlock.Wall {
    private ZoneSignBlock(Properties properties) { super(properties, true); }

    static final class Standing extends ZoneSignBlock {
        static final IntegerProperty ROTATION = BlockStateProperties.ROTATION_16;
        private static final VoxelShape[] OUTLINES = makeOutlines();

        Standing(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(ROTATION, 0));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(ROTATION);
        }

        @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(ROTATION, RotationSegment.convertToSegment(context.getRotation() + 180.0f));
        }

        // Deliberately keep the legacy floor sign's support and survival semantics.
        @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return OUTLINES[state.getValue(ROTATION)];
        }

        @Override protected BlockState rotate(BlockState state, Rotation rotation) {
            return state.setValue(ROTATION, rotation.rotate(state.getValue(ROTATION), 16));
        }

        @Override protected BlockState mirror(BlockState state, Mirror mirror) {
            return state.setValue(ROTATION, mirror.mirror(state.getValue(ROTATION), 16));
        }

        private static VoxelShape[] makeOutlines() {
            VoxelShape[] shapes = new VoxelShape[16];
            // VoxelShape boxes are axis-aligned; use the rotated board/post bounds.
            for (int i = 0; i < shapes.length; i++) {
                int quadrant = i % 4;
                double angle = Math.PI * quadrant / 8.0;
                double cos = Math.cos(angle), sin = Math.sin(angle);
                double x = 7 * cos + sin, z = 7 * sin + cos, post = cos + sin;
                if ((i / 4) % 2 != 0) { double swap = x; x = z; z = swap; }
                shapes[i] = Shapes.or(box(8-x, 8, 8-z, 8+x, 16, 8+z), box(8-post, 0, 8-post, 8+post, 8, 8+post));
            }
            return shapes;
        }
    }

    static final class Wall extends ZoneSignBlock {
        static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
        private static final VoxelShape NORTH = box(1, 4, 14, 15, 12, 16);
        private static final VoxelShape EAST = box(0, 4, 1, 2, 12, 15);
        private static final VoxelShape SOUTH = box(1, 4, 0, 15, 12, 2);
        private static final VoxelShape WEST = box(14, 4, 1, 16, 12, 15);

        Wall(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override public String getDescriptionId() { return asItem().getDescriptionId(); }

        @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
            for (Direction towardSupport : context.getNearestLookingDirections()) {
                if (!towardSupport.getAxis().isHorizontal()) continue;
                BlockState candidate = defaultBlockState().setValue(FACING, towardSupport.getOpposite());
                if (candidate.canSurvive(context.getLevel(), context.getClickedPos())) return candidate;
            }
            return null;
        }

        @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            // Same support predicate and position as the vanilla wall sign.
            return level.getBlockState(pos.relative(state.getValue(FACING).getOpposite())).isSolid();
        }

        @Override protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor, LevelAccessor level,
                                                   BlockPos pos, BlockPos neighborPos) {
            // Let vanilla destroy the block with its normal drop flags and dispatch onRemove once.
            if (side == state.getValue(FACING).getOpposite() && !state.canSurvive(level, pos)) {
                return Blocks.AIR.defaultBlockState();
            }
            return super.updateShape(state, side, neighbor, level, pos, neighborPos);
        }

        @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return switch (state.getValue(FACING)) {
                case EAST -> EAST;
                case SOUTH -> SOUTH;
                case WEST -> WEST;
                default -> NORTH;
            };
        }

        @Override protected BlockState rotate(BlockState state, Rotation rotation) {
            return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
        }

        @Override protected BlockState mirror(BlockState state, Mirror mirror) {
            return state.rotate(mirror.getRotation(state.getValue(FACING)));
        }
    }
}
