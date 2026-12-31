package dk.trains.wagon.infrastructure;

import static net.minecraft.world.level.block.Block.box;

import com.simibubi.create.AllBlocks;

import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.VoxelShape;

enum Fitting {
    CONTROLS,
    DRIVER;

    static VoxelShape rotated(
            int turns, double x, double y, double z, double X, double Y, double Z) {
        return switch (turns) {
            case 1 -> box(16 - Z, y, x, 16 - z, Y, X);
            case 2 -> box(16 - X, y, 16 - Z, 16 - x, Y, 16 - z);
            case 3 -> box(z, y, 16 - X, Z, Y, 16 - x);
            default -> box(x, y, z, X, Y, Z);
        };
    }

    static boolean equipment(BlockState state) {
        return state.is(Trains.PASSENGER_SEAT.get())
                || state.is(Trains.DRIVER.get())
                || state.is(Trains.CONSOLE.get())
                || AllBlocks.SEATS.contains(state.getBlock())
                || AllBlocks.TRAIN_CONTROLS.has(state)
                || AllBlocks.BLAZE_BURNER.has(state);
    }

    BlockState builtIn(Direction back) {
        if (this == CONTROLS) {
            return AllBlocks.TRAIN_CONTROLS
                    .getDefaultState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, back);
        }
        return AllBlocks.SEATS.get(DyeColor.BLACK).getDefaultState();
    }
}
