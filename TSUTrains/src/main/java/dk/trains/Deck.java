package dk.trains;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.api.contraption.BlockMovementChecks.CheckResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.*;

class Deck extends Block {
    static final DirectionProperty BACK = BlockStateProperties.HORIZONTAL_FACING;
    static final IntegerProperty ROW = IntegerProperty.create("row", 0, 19);
    static final IntegerProperty COL = IntegerProperty.create("col", 0, 4);

    static final BooleanProperty RAISED = BooleanProperty.create("raised");
    static final BooleanProperty INTEGRATED = BooleanProperty.create("integrated");

    Deck(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(INTEGRATED, false).setValue(RAISED, false));
    }

    static boolean doorSlot(int row, int col) {
        return (col == 0 || col == 4) && (row == 5 || row == 6 || row == 15 || row == 16);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BACK, ROW, COL, INTEGRATED, RAISED);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(BACK, rotation.rotate(state.getValue(BACK)));
    }

    private static BlockPos origin(BlockState state, BlockPos pos) {
        var back = state.getValue(BACK);
        if (state.getValue(RAISED)) pos = pos.below();
        return pos.relative(back, -state.getValue(ROW)).relative(back.getClockWise(), -state.getValue(COL));
    }

    static CheckResult attached(BlockState state, Level level, BlockPos pos, Direction dir) {
        if (dir == Direction.UP && AllBlocks.SMALL_BOGEY.has(state)) {
            var floor = level.getBlockState(pos.above());
            if (floor.is(Trains.DECK.get()))
                return attached(floor, level, pos.above(), Direction.DOWN);
        }
        if (dir == Direction.DOWN && (AllBlocks.TRAIN_DOOR.has(state) || state.is(Trains.DOOR.get()))) {
            var floor = level.getBlockState(pos.below());
            if (state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
                if (!floor.is(state.getBlock())) return CheckResult.PASS;
                floor = level.getBlockState(pos.below(2));
            }
            if (floor.is(Trains.DECK.get()))
                return CheckResult.of(doorSlot(floor.getValue(ROW), floor.getValue(COL)));
        }
        if (dir == Direction.DOWN && Fitting.equipment(state)) {
            var floor = level.getBlockState(pos.below());
            if (floor.is(Trains.DECK.get())) {
                var fitting = Fitting.at(floor.getValue(ROW), floor.getValue(COL));
                return CheckResult.of(fitting.raised == floor.getValue(RAISED) && fitting.accepts(state));
            }
        }
        if (!state.is(Trains.DECK.get())) return CheckResult.PASS;
        var target = pos.relative(dir);
        var other = level.getBlockState(target);
        if (dir == Direction.DOWN && !state.getValue(RAISED))
            return CheckResult.of(AllBlocks.SMALL_BOGEY.has(other)
                    && Layout.pivot(state.getValue(ROW) * Layout.WIDTH + state.getValue(COL)));
        return CheckResult.of(other.is(Trains.DECK.get()) && other.getValue(BACK) == state.getValue(BACK)
                && origin(state, pos).equals(origin(other, target)));
    }

    // Create removes blocks during assembly without playerWillDestroy.
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide) {
            var base = state.getValue(RAISED) ? level.getBlockState(pos.below()) : state;
            var start = origin(state, pos);
            var back = state.getValue(BACK);
            for (int i = 0; i < 20; i++) for (int j = 0; j < 5; j++) {
                var p = start.relative(back, i).relative(back.getClockWise(), j);
                var part = level.getBlockState(p);
                if (!part.is(this) || part.getValue(BACK) != back || !origin(part, p).equals(start)) continue;
                var fitting = Fitting.at(i, j);
                if (fitting != Fitting.NONE) {
                    var support = fitting.raised ? p.above() : p;
                    var mount = level.getBlockState(support);
                    if (mount.is(this) && mount.getValue(BACK) == back && origin(mount, support).equals(start)) {
                        var equipment = level.getBlockState(support.above());
                        if (fitting.accepts(equipment)) {
                            boolean removable = !mount.getValue(INTEGRATED) || AllBlocks.BLAZE_BURNER.has(equipment);
                            level.destroyBlock(support.above(), removable && !player.isCreative(), player);
                        }
                        if (fitting.raised && !support.equals(pos)) level.removeBlock(support, false);
                    }
                }
                if (doorSlot(i, j)) {
                    var leaf = level.getBlockState(p.above());
                    if (leaf.is(Trains.DOOR.get()) || AllBlocks.TRAIN_DOOR.has(leaf)) {
                        level.destroyBlock(p.above(), !player.isCreative() && AllBlocks.TRAIN_DOOR.has(leaf), player);
                        if (level.getBlockState(p.above(2)).is(leaf.getBlock()))
                            level.removeBlock(p.above(2), false);
                    }
                }
                if (!p.equals(pos)) level.removeBlock(p, false);
            }
            if (!base.is(this)) return super.playerWillDestroy(level, pos, state, player);
            var item = base.getValue(INTEGRATED) ? Trains.INTEGRATED : Trains.BODY;
            if (!player.isCreative()) popResource(level, pos, item.get().getDefaultInstance());
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
