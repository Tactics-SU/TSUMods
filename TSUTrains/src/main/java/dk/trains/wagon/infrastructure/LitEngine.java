package dk.trains.wagon.infrastructure;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

// Only the two diesels, tram and coach have switchable lamps.
public final class LitEngine extends Engine {
    static final BooleanProperty LIT = BlockStateProperties.LIT;

    LitEngine(Properties properties, Stock stock) {
        super(
                properties.lightLevel(
                        state -> {
                            int power = TrainLights.power(stock, cell(state));
                            return power == 8 || state.getValue(LIT) ? power : 0;
                        }),
                stock);
        registerDefaultState(defaultBlockState().setValue(LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LIT);
    }

    @Override
    protected void onPlace(
            BlockState state, Level world, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, world, pos, old, moving);
        if (!world.isClientSide && !old.is(this) && TrainLights.power(stock, cell(state)) > 8) {
            world.scheduleTick(pos, this, 2);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel world, BlockPos pos, RandomSource random) {
        int id = cell(state);
        if (TrainLights.power(stock, id) <= 8) {
            return;
        }
        boolean lit = state.getValue(LIT);
        boolean needed = TrainLights.dark(world, pos.above(stock.top + 1 - id / Layout.AREA), lit);
        if (needed != lit) {
            world.setBlock(pos, state.setValue(LIT, needed), Block.UPDATE_CLIENTS);
        }
        world.scheduleTick(pos, this, 10);
    }
}
