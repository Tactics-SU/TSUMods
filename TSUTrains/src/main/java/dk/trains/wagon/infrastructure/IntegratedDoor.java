package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.decoration.slidingDoor.SlidingDoorBlock;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Same moving leaf and renderer as Create, with an inset skin on the low-roof series. */
public final class IntegratedDoor extends SlidingDoorBlock {
    public static final EnumProperty<DyeColor> PAINT = EnumProperty.create("paint", DyeColor.class);
    static final BooleanProperty SERIES = BooleanProperty.create("series");

    IntegratedDoor(Properties properties) {
        super(properties, TRAIN_SET_TYPE.get(), false);
        registerDefaultState(
                defaultBlockState().setValue(SERIES, false).setValue(PAINT, DyeColor.CYAN));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(SERIES, PAINT);
    }

    @Override
    public VoxelShape getShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        var shape = super.getShape(state, level, pos, ctx);
        if (!state.getValue(SERIES)) {
            return shape;
        }
        var inward = state.getValue(FACING);
        return shape.move(inward.getStepX() / 8d, 0, inward.getStepZ() / 8d);
    }
}
