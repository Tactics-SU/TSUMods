package dk.trains;

import com.simibubi.create.AllBlocks;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

// Zero-based coordinates from the cab end of Berezka-07.nbt.
enum Fitting {
    NONE(false), CONTROLS(true), DRIVER(true), PASSENGER(false), REAR(true);

    final boolean raised;

    Fitting(boolean raised) {
        this.raised = raised;
    }

    static Fitting at(int row, int col) {
        if (col == 2 && row == 2) return CONTROLS;
        if (col == 2 && row == 3) return DRIVER;
        if (col == 1 || col == 3) {
            if (row >= 8 && row <= 13) return PASSENGER;
            if (row == 17) return REAR;
        }
        return NONE;
    }

    static boolean equipment(BlockState state) {
        return state.is(Trains.DRIVER.get()) || state.is(Trains.CONSOLE.get()) || AllBlocks.SEATS.contains(state.getBlock()) || AllBlocks.TRAIN_CONTROLS.has(state)
                || AllBlocks.BLAZE_BURNER.has(state);
    }

    boolean accepts(BlockState state) {
        return switch (this) {
            case CONTROLS -> AllBlocks.TRAIN_CONTROLS.has(state);
            case DRIVER -> AllBlocks.SEATS.contains(state.getBlock()) || AllBlocks.BLAZE_BURNER.has(state);
            case PASSENGER, REAR -> AllBlocks.SEATS.contains(state.getBlock());
            default -> false;
        };
    }

    BlockState builtIn(Direction back) {
        if (this == CONTROLS) return AllBlocks.TRAIN_CONTROLS.getDefaultState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, back);
        return AllBlocks.SEATS.get(this == DRIVER ? DyeColor.BLACK : DyeColor.CYAN).getDefaultState();
    }
}
