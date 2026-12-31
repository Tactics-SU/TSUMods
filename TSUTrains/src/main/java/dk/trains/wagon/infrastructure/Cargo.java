package dk.trains.wagon.infrastructure;

import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Map;

public final class Cargo extends MovingInteractionBehaviour {
    static boolean component(BlockState state) {
        return state.is(Trains.CELL.get())
                || Stock.BATTERY.available() && state.is(Battery.port())
                || state.is(Trains.HOLD.get())
                || state.is(Trains.BIN.get())
                || state.is(Trains.CARGO_PORT.get())
                || state.is(Trains.VESSEL.get())
                || state.is(Trains.FLUID_PORT.get())
                || state.is(Trains.GAUGE.get());
    }

    static List<Integer> rows() {
        return Layout.SPEC.connectorZones().get("box").rows();
    }

    public static boolean showsCount(Stock stock, int row, int col) {
        // Facing the low-column wall, the highest row is on the viewer's left.
        int length = Layout.LENGTH / stock.bins();
        return row % length == (col == 0 ? length - 3 : 2);
    }

    static int binRow(Stock stock, int row) {
        int length = Layout.LENGTH / stock.bins();
        return row / length * length + 2;
    }

    static int vessels(Stock stock) {
        return Layout.SPEC.vehicles().get(stock.id).vessels();
    }

    public static int tankRow(Stock stock, int row) {
        int length = Layout.LENGTH / vessels(stock);
        return (row / length) * length + 2;
    }

    static boolean loaded(BlockGetter level, BlockState state, BlockPos pos) {
        Direction back = state.getValue(Engine.BACK);
        BlockPos axis = Engine.origin(state, pos).relative(back.getClockWise(), Layout.CENTER);
        int count = vessels(((Engine) state.getBlock()).stock);
        for (int row = 2; row < Layout.LENGTH; row += Layout.LENGTH / count) {
            if (!(level.getBlockEntity(axis.relative(back, row).above())
                            instanceof Vessel.Tank tank)
                    || tank.getBlockState().getValue(Vessel.COUNT) != count
                    || tank.getTankInventory().getFluidAmount() > 0) {
                return true;
            }
        }
        return false;
    }

    private static BlockState fitting(Stock stock, Direction back, int row, int col, int y) {
        boolean liquid = stock.tanker();
        if (!stock.cargo()) {
            return null;
        }
        if (stock.battery()) {
            int length = Layout.LENGTH / stock.cells();
            if (y == 1 && col == Layout.CENTER && row % length == 2) {
                return Trains.CELL.get().defaultBlockState().setValue(Battery.COUNT, stock.cells());
            }
        }
        if (stock.freight()
                && !stock.goods()
                && y == 3
                && rows().contains(row)
                && (col == 0 || col == Layout.WIDTH - 1)) {
            return Trains.GAUGE.get().defaultBlockState().setValue(Engine.BACK, back);
        }
        if (stock.freight() && col == Layout.CENTER && y == 1 && row == binRow(stock, row)) {
            return (stock.goods() ? Trains.HOLD.get() : Trains.BIN.get())
                    .defaultBlockState()
                    .setValue(Bin.COUNT, stock.bins());
        }
        if (liquid && col == Layout.CENTER && y == 1 && row == tankRow(stock, row)) {
            return Trains.VESSEL.get().defaultBlockState().setValue(Vessel.COUNT, vessels(stock));
        }
        if ((liquid || stock.battery())
                && y == 2
                && rows().contains(row < Layout.LENGTH / 2 ? row - 1 : row + 1)
                && (col == 0 || col == Layout.WIDTH - 1)) {
            return Trains.GAUGE.get().defaultBlockState().setValue(Engine.BACK, back);
        }
        if (!rows().contains(row)) {
            return null;
        }
        var face = col == 0 ? Layout.Face.SIDE_LOW_COLUMN : Layout.Face.SIDE_HIGH_COLUMN;
        int layer = y + Layout.SPEC.bodyOffset();
        boolean roof = Layout.allowsConnector(stock, Layout.Face.ROOF, row, col, layer);
        if (roof || y == 2 && Layout.allowsConnector(stock, face, row, col, layer)) {
            if (!stock.available()) {
                return null;
            }
            var out =
                    roof
                            ? Direction.UP
                            : col == 0 ? back.getCounterClockWise() : back.getClockWise();
            return (stock.battery()
                            ? Battery.port()
                            : (liquid ? Trains.FLUID_PORT : Trains.CARGO_PORT).get())
                    .defaultBlockState()
                    .setValue(DirectionalBlock.FACING, out);
        }
        return null;
    }

    static void fit(
            Stock stock,
            Map<BlockPos, BlockState> plan,
            BlockPos pos,
            Direction back,
            int row,
            int col) {
        for (int y = 1; y <= stock.top; y++) {
            var state = fitting(stock, back, row, col, y);
            if (state != null) {
                plan.put(pos.above(y), state);
            }
        }
    }

    private static int projection(BlockPos delta, Direction axis) {
        return delta.getX() * axis.getStepX() + delta.getZ() * axis.getStepZ();
    }

    static boolean matches(BlockState body, BlockPos from, BlockState part, BlockPos pos) {
        if (!component(part)) {
            return false;
        }
        var back = body.getValue(Engine.BACK);
        var delta = pos.subtract(Engine.origin(body, from));
        var expected =
                fitting(
                        ((Engine) body.getBlock()).stock,
                        back,
                        projection(delta, back),
                        projection(delta, back.getClockWise()),
                        delta.getY());
        return expected != null && part.is(expected.getBlock());
    }

    static boolean fixed(BlockGetter level, BlockPos pos, BlockState part) {
        if (!component(part)) {
            return false;
        }
        for (var dir : Direction.values()) {
            var p = pos.relative(dir);
            var body = level.getBlockState(p);
            if (body.getBlock() instanceof Engine && matches(body, p, part, pos)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean handlePlayerInteraction(
            Player player, InteractionHand hand, BlockPos pos, AbstractContraptionEntity entity) {
        var info = entity.getContraption().getBlocks().get(pos);
        return info != null && open(player, info.state(), pos, entity);
    }

    static boolean open(
            Player player, BlockState state, BlockPos pos, AbstractContraptionEntity entity) {
        if (state.is(Trains.GAUGE.get())) {
            // Two blocks down is the tanker floor or the freight side wall.
            pos = pos.below(2);
            if (entity == null) {
                state = player.level().getBlockState(pos);
            } else {
                var info = entity.getContraption().getBlocks().get(pos);
                if (info == null) {
                    return false;
                }
                state = info.state();
            }
        }
        if (!(state.getBlock() instanceof Engine body)) {
            return false;
        }
        if (body.stock.goods()) {
            return GoodsMenu.open(player, state, pos, entity, body.stock);
        }
        if (body.stock.battery()) {
            return Battery.inspect(player, state, pos, entity, body.stock);
        }
        if (body.stock.tanker()) {
            return TankMenu.open(player, state, pos, entity, body.stock);
        }
        return body.stock.freight() && BinMenu.open(player, state, pos, entity, body.stock);
    }
}
