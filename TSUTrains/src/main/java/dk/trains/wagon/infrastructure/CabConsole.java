package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.contraptions.actors.trainControls.ControlsBlock;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class CabConsole extends ControlsBlock {
    private static final VoxelShape[] DESK = new VoxelShape[4];

    static {
        // South faces the seat in model space. Include both raised grips in hit tests.
        for (int turns = 0; turns < 4; turns++) {
            DESK[turns] =
                    Shapes.or(
                            box(0, 0, 0, 16, 7, 16),
                            Fitting.rotated(turns, 0, 7, 0, 16, 11, 11),
                            Fitting.rotated(turns, 0, 11, 0, 16, 13, 5),
                            Fitting.rotated(turns, .6, 11, 5, 4.2, 14.4, 7),
                            Fitting.rotated(turns, 11.8, 11, 7.7, 15.4, 13.4, 9.7));
        }
    }

    CabConsole(Properties properties) {
        super(properties);
    }

    @Override
    public VoxelShape getShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return DESK[state.getValue(FACING).get2DDataValue()];
    }

    @Override
    public VoxelShape getCollisionShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return getShape(state, level, pos, ctx);
    }
}
