package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

final class PassengerSeat extends SeatBlock {
    // The local south edge carries the backrest. Keep Create's sitting height
    // and collision behaviour, but allow targeting the arms and back as well.
    static final DirectionProperty BACK = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape[] OUTLINES = new VoxelShape[4];

    static {
        for (int i = 0; i < 4; i++) {
            OUTLINES[i] =
                    Shapes.or(
                            Fitting.rotated(i, .5, 1, 1, 15.5, 4, 16),
                            Fitting.rotated(i, 1, 4, 13, 15, 21, 16),
                            Fitting.rotated(i, .5, 4, 3, 2, 9, 13),
                            Fitting.rotated(i, 14, 4, 3, 15.5, 9, 13));
        }
    }

    PassengerSeat(Properties properties) {
        super(properties, DyeColor.CYAN);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(BACK);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(BACK, rotation.rotate(state.getValue(BACK)));
    }

    @Override
    public VoxelShape getShape(
            BlockState state, BlockGetter world, BlockPos pos, CollisionContext ctx) {
        return OUTLINES[state.getValue(BACK).get2DDataValue()];
    }

    @Override
    protected ItemInteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level world,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit) {
        // Create normally replaces a dyed seat with a standalone seat block.
        return super.useItemOn(ItemStack.EMPTY, state, world, pos, player, hand, hit);
    }
}
