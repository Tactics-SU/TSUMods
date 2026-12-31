package dk.trains.wagon.infrastructure;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllBogeyStyles;
import com.simibubi.create.api.contraption.BlockMovementChecks.CheckResult;
import com.simibubi.create.content.decoration.slidingDoor.SlidingDoorBlock;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlockEntity;
import com.simibubi.create.content.trains.bogey.BogeySizes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.LinkedHashMap;
import java.util.Map;

public class Engine extends Block {
    public static final DirectionProperty BACK = BlockStateProperties.HORIZONTAL_FACING;
    // One mesh section per longitudinal row. The remaining cells provide collision and selection.
    // IDs 0..599 remain unchanged. Each additional colour uses just the 20
    // mesh anchors, leaving the collision cells shared by every livery.
    static final int PAINT_BASE = Layout.AREA * Layout.SPEC.layers();
    public static final IntegerProperty PART =
            IntegerProperty.create(
                    "part",
                    0,
                    PAINT_BASE + (Layout.SPEC.paintOrder().size() - 1) * Layout.LENGTH - 1);

    public static int section(int row, int paint) {
        return paint == 0
                ? row * Layout.WIDTH + Layout.SPEC.renderColumn()
                : PAINT_BASE + (paint - 1) * Layout.LENGTH + row;
    }

    public static int cell(BlockState state) {
        if (CargoEngine.straight(state)) {
            return section(state.getValue(CargoEngine.ROW), 0);
        }
        int raw = state.getValue(PART);
        return raw < PAINT_BASE ? raw : section((raw - PAINT_BASE) % Layout.LENGTH, 0);
    }

    public final Stock stock;

    Engine(Properties properties, Stock stock) {
        super(properties);
        this.stock = stock;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(Engine.BACK, PART);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(Engine.BACK, rotation.rotate(state.getValue(Engine.BACK)));
    }

    public static BlockPos origin(BlockState state, BlockPos pos) {
        var back = state.getValue(Engine.BACK);
        int id = cell(state);
        return pos.below(id / Layout.AREA)
                .relative(back, -(id % Layout.AREA / Layout.WIDTH))
                .relative(back.getClockWise(), -(id % Layout.WIDTH));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        int id = cell(state);
        return id < Layout.AREA && id % Layout.WIDTH == Layout.SPEC.renderColumn()
                ? RenderShape.MODEL
                : RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(
            BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        int id = cell(state), row = id % Layout.AREA / Layout.WIDTH, y = id / Layout.AREA;
        if ((stock.freight() || stock.battery()) && y == 4) {
            return lowRoof(state, row, id % Layout.WIDTH);
        }
        if (!stock.powered() && !stock.passenger()) {
            return Shapes.block();
        }
        // Old express coaches may still have the former full-height crown.
        if (stock == Stock.COACH && y == 5) {
            return Shapes.empty();
        }
        if (y == 4 && stock.lowRoofSeries()) {
            return lowRoof(state, row, id % Layout.WIDTH);
        }
        if (stock.partition(row)
                && y >= 1
                && y <= 3
                && Math.abs(id % Layout.WIDTH - Layout.CENTER) < 2) {
            return switch (state.getValue(Engine.BACK)) {
                case SOUTH -> box(0, 0, 0, 16, 16, 3);
                case NORTH -> box(0, 0, 13, 16, 16, 16);
                case EAST -> box(0, 0, 0, 3, 16, 16);
                case WEST -> box(13, 0, 0, 16, 16, 16);
                default -> throw new IllegalStateException("Vertical partition");
            };
        }
        if (stock.powered() && !stock.passenger() && row < 14 && y == 3) {
            return box(0, 0, 0, 16, 8, 16);
        }
        if (stock.passenger() && y == 5) {
            int col = id % Layout.WIDTH;
            return switch (col) {
                case 0 -> Shapes.or(box(3, 0, 0, 8, 5, 16), box(8, 0, 0, 16, 11, 16));
                case 4 -> Shapes.or(box(0, 0, 0, 8, 11, 16), box(8, 0, 0, 13, 5, 16));
                case 1 -> Shapes.or(box(0, 0, 0, 8, 13, 16), box(8, 0, 0, 16, 15, 16));
                case 3 -> Shapes.or(box(0, 0, 0, 8, 15, 16), box(8, 0, 0, 16, 13, 16));
                default -> Shapes.block();
            };
        }
        if (stock.passenger() && y == 4) {
            return box(0, 5, 0, 16, 16, 16);
        }
        if (row >= 14 && y == 4) {
            return box(0, 7, 0, 16, 15, 16);
        }
        return Shapes.block();
    }

    // The common 3.78-block crown is rounded to sixteenths. Keep the
    // machine room solid below the roof, with headroom in both cabs.
    private VoxelShape lowRoof(BlockState state, int row, int col) {
        int bottom =
                (stock.freight() || stock.battery()) || stock == Stock.FRONT_DIESEL && row >= 6
                        ? 0
                        : stock.passenger() ? 3 : 4;
        if (col != 0 && col != Layout.WIDTH - 1) {
            boolean equipment =
                    switch (stock) {
                        case COACH, TRAM -> row <= 2 || row >= 17;
                        case DIESEL -> row <= 18;
                        case FRONT_DIESEL -> row == 7 || row == 9 || row >= 13 && row <= 18;
                        default -> false;
                    };
            return box(0, bottom, 0, 16, equipment ? 16 : 13, 16);
        }
        var outward = state.getValue(Engine.BACK).getClockWise();
        if (col == 0) {
            outward = outward.getOpposite();
        }
        return switch (outward) {
            case EAST -> Shapes.or(box(0, bottom, 0, 8, 13, 16), box(8, bottom, 0, 14, 10, 16));
            case WEST -> Shapes.or(box(8, bottom, 0, 16, 13, 16), box(2, bottom, 0, 8, 10, 16));
            case SOUTH -> Shapes.or(box(0, bottom, 0, 16, 13, 8), box(0, bottom, 8, 16, 10, 14));
            case NORTH -> Shapes.or(box(0, bottom, 8, 16, 13, 16), box(0, bottom, 2, 16, 10, 8));
            default -> throw new IllegalStateException("Vertical carriage");
        };
    }

    private boolean shell(int row, int col, int y) {
        int offset = Math.abs(col - 2);
        if (stock.passenger()) {
            return y == 0
                    || y >= 4
                    || row == 0
                    || row == 19
                    || offset == 2
                    || stock.partition(row)
                    || y == 1 && stock.cabMount(row, col);
        }
        if (!stock.powered()) {
            if (y == 0) {
                return true;
            }
            if ((stock.freight() || stock.battery())) {
                return true;
            }
            if (row == 0 || row == 19) {
                return false;
            }
            if (stock.tanker()) {
                return offset < 2 || y <= 3;
            }
            return y <= stock.top;
        }
        if (stock == Stock.FRONT_DIESEL) {
            if (row >= 6) {
                return true;
            }
            return y == 0
                    || y == 4
                    || row == 0
                    || row == 5
                    || offset == 2
                    || y == 1 && stock.cabMount(row, col);
        }
        if (row < 2) {
            return y == 0 && offset <= 1;
        }
        if (row < 14) {
            return offset <= 1 && (y < 3 || y == 3 && offset == 0);
        }
        if (y == 0 || y == 4 || row == 14 || row == 19 || offset == 2) {
            return true;
        }
        return y == 1 && stock.cabMount(row, col);
    }

    void column(
            Map<BlockPos, BlockState> plan,
            BlockPos pos,
            Direction back,
            int row,
            int col,
            Livery paint,
            boolean straight) {
        var part = stock.block.get().defaultBlockState().setValue(Engine.BACK, back);
        for (int y = 0; y <= stock.top; y++) {
            if (!shell(row, col, y)) {
                continue;
            }
            boolean anchor = y == 0 && col == Layout.SPEC.renderColumn();
            if (anchor && straight) {
                plan.put(
                        pos,
                        stock.straight
                                .get()
                                .defaultBlockState()
                                .setValue(BACK, back)
                                .setValue(CargoEngine.ROW, row)
                                .setValue(CargoEngine.COLOR, paint.index(row)));
            } else {
                int id =
                        anchor
                                ? section(row, paint.index(row))
                                : y * Layout.AREA + row * Layout.WIDTH + col;
                plan.put(pos.above(y), part.setValue(PART, id));
            }
        }
        if (stock.cargo()) {
            Cargo.fit(stock, plan, pos, back, row, col);
        }
        if (stock.door(row, col)) {
            var facing = col == 0 ? back.getClockWise() : back.getCounterClockWise();
            // A pair slides away from its shared seam. Single cab doors keep their original hinge.
            Direction partner =
                    stock.passenger() && stock.door(row + 1, col) ? back : back.getOpposite();
            var leaf =
                    Trains.DOOR
                            .get()
                            .defaultBlockState()
                            .setValue(DoorBlock.FACING, facing)
                            .setValue(IntegratedDoor.SERIES, stock.lowRoofSeries())
                            .setValue(IntegratedDoor.PAINT, paint.body())
                            .setValue(
                                    DoorBlock.HINGE,
                                    facing.getClockWise() == partner
                                            ? DoorHingeSide.LEFT
                                            : DoorHingeSide.RIGHT)
                            .setValue(SlidingDoorBlock.VISIBLE, true);
            plan.put(pos.above(), leaf.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
            plan.put(pos.above(2), leaf.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        }
        if (stock.partition(row) && col == Layout.CENTER) {
            var service =
                    Trains.SERVICE
                            .get()
                            .defaultBlockState()
                            .setValue(DoorBlock.FACING, back)
                            .setValue(DoorBlock.HINGE, DoorHingeSide.LEFT);
            plan.put(pos.above(), service.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
            plan.put(pos.above(2), service.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        }
        if (stock.seat(row, col)) {
            plan.put(
                    pos.above(),
                    Trains.PASSENGER_SEAT
                            .get()
                            .defaultBlockState()
                            .setValue(
                                    PassengerSeat.BACK,
                                    stock.profile.seatPairs().contains(row)
                                            ? back
                                            : back.getOpposite()));
        }
        if (stock.cabMount(row, col)) {
            plan.put(
                    pos.above(2),
                    row != stock.profile.controls()
                            ? (stock.lowRoofSeries()
                                    ? Trains.DRIVER
                                            .get()
                                            .defaultBlockState()
                                            .setValue(CabConsole.FACING, back)
                                    : Fitting.DRIVER.builtIn(back))
                            : stock.lowRoofSeries()
                                    ? Trains.CONSOLE
                                            .get()
                                            .defaultBlockState()
                                            .setValue(CabConsole.FACING, back)
                                    : Fitting.CONTROLS.builtIn(back));
        }
    }

    static boolean mounted(BlockState base, BlockState state) {
        if (!(base.getBlock() instanceof Engine vehicle)) {
            return false;
        }
        int id = cell(base);
        if (id < Layout.AREA
                && vehicle.stock.partition(id / Layout.WIDTH)
                && id % Layout.WIDTH == Layout.CENTER) {
            return state.is(Trains.SERVICE.get());
        }
        if (id < Layout.AREA && vehicle.stock.door(id / Layout.WIDTH, id % Layout.WIDTH)) {
            return state.is(Trains.DOOR.get());
        }
        if (id < Layout.AREA && vehicle.stock.seat(id / Layout.WIDTH, id % Layout.WIDTH)) {
            return state.is(Trains.PASSENGER_SEAT.get())
                    || AllBlocks.SEATS.contains(state.getBlock());
        }
        int row = id % Layout.AREA / Layout.WIDTH;
        if (id / Layout.AREA != 1 || !vehicle.stock.cabMount(row, id % Layout.WIDTH)) {
            return false;
        }
        return row == vehicle.stock.profile.controls()
                ? AllBlocks.TRAIN_CONTROLS.has(state) || state.is(Trains.CONSOLE.get())
                : state.is(Trains.DRIVER.get())
                        || AllBlocks.SEATS.contains(state.getBlock())
                        || vehicle.stock.lowRoofSeries() && AllBlocks.BLAZE_BURNER.has(state);
    }

    private static final ResourceLocation BLOMBERG = ResourceLocation.parse("railways:blomberg");

    static final ResourceLocation LARGE_DOUBLE =
            ResourceLocation.parse("railways:large_create_style_0_4_0");

    static boolean largeDouble(BlockState state) {
        var style = AllBogeyStyles.BOGEY_STYLES.get(LARGE_DOUBLE);
        return style != null
                && style.validSizes().contains(BogeySizes.LARGE)
                && state.is(style.getBlockForSize(BogeySizes.LARGE));
    }

    static boolean doubleAxle(BlockState state) {
        if (largeDouble(state)) {
            return true;
        }
        var style = AllBogeyStyles.BOGEY_STYLES.get(BLOMBERG);
        return style != null && state.is(style.getBlockForSize(BogeySizes.SMALL));
    }

    static void style(Level level, BlockPos pos) {
        if (largeDouble(level.getBlockState(pos))) {
            return;
        }
        var style = AllBogeyStyles.BOGEY_STYLES.get(BLOMBERG);
        if (style != null && level.getBlockEntity(pos) instanceof AbstractBogeyBlockEntity bogey) {
            bogey.setBogeyStyle(style);
        }
    }

    static CheckResult attached(BlockState state, Level level, BlockPos pos, Direction dir) {
        if (Cargo.component(state)) {
            var adjacent = pos.relative(dir);
            var body = level.getBlockState(adjacent);
            if (body.getBlock() instanceof Engine && Cargo.matches(body, adjacent, state, pos)) {
                return CheckResult.SUCCESS;
            }
        }
        if (!(state.getBlock() instanceof Engine)
                && dir.getAxis().isHorizontal()
                && !AllBlocks.SMALL_BOGEY.has(state)
                && !doubleAxle(state)) {
            return CheckResult.PASS;
        }
        var next = pos.relative(dir);
        var other = level.getBlockState(next);
        if (state.getBlock() instanceof Engine) {
            int id = cell(state);
            // The bogey replaces a centre floor cell. Check the neighbouring cell
            // in local coordinates so adjacent cars cannot attach at their ends.
            if (dir.getAxis().isHorizontal()
                    && id < Layout.AREA
                    && (AllBlocks.SMALL_BOGEY.has(other) || doubleAxle(other))) {
                var back = state.getValue(Engine.BACK);
                int delta =
                        dir == back
                                ? Layout.WIDTH
                                : dir == back.getOpposite()
                                        ? -Layout.WIDTH
                                        : dir == back.getClockWise() ? 1 : -1;
                return CheckResult.of(Layout.pivot(id + delta));
            }
            // Also support previously placed raised bodies and cab mounts over bogeys.
            if (dir == Direction.DOWN && (Layout.pivot(id) || Layout.pivot(id - Layout.AREA))) {
                return CheckResult.of(AllBlocks.SMALL_BOGEY.has(other) || doubleAxle(other));
            }
            return CheckResult.of(
                    (other.is(state.getBlock())
                                    || other.getBlock() instanceof Engine e
                                            && (e.stock == ((Engine) state.getBlock()).stock
                                                    || Sections.eligible(
                                                                    ((Engine) state.getBlock())
                                                                            .stock)
                                                            && Sections.eligible(e.stock)))
                            && other.getValue(Engine.BACK) == state.getValue(Engine.BACK)
                            && origin(state, pos).equals(origin(other, next)));
        }
        if (dir != Direction.DOWN
                && other.getBlock() instanceof Engine
                && (AllBlocks.SMALL_BOGEY.has(state) || doubleAxle(state))) {
            return attached(other, level, next, dir.getOpposite());
        }
        if (dir == Direction.DOWN && mounted(other, state)) {
            return CheckResult.SUCCESS;
        }
        return CheckResult.PASS;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (stock.cargo() && Cargo.open(player, state, pos, null)) {
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useWithoutItem(state, level, pos, player, hit);
    }

    @Override
    public BlockState playerWillDestroy(
            Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide) {
            var plan = new LinkedHashMap<BlockPos, BlockState>();
            var start = origin(state, pos);
            var back = state.getValue(Engine.BACK);
            var layout = Sections.eligible(stock) ? Sections.read(level, start, back, null) : null;
            boolean straight =
                    stock.cargo()
                            && CargoEngine.straight(
                                    level.getBlockState(
                                            start.relative(
                                                    back.getClockWise(),
                                                    Layout.SPEC.renderColumn())));
            Livery paint =
                    Livery.recover(
                            level, start, back, layout == null ? this : layout.at(0).block.get());
            for (int row = 0; row < Layout.LENGTH; row++) {
                for (int col = 0; col < Layout.WIDTH; col++) {
                    (layout == null ? this : layout.at(row / Sections.STEP).block.get())
                            .column(
                                    plan,
                                    start.relative(back, row).relative(back.getClockWise(), col),
                                    back,
                                    row,
                                    col,
                                    paint,
                                    straight);
                }
            }
            // Remove only matching legacy PARTs, never a new neighbour above the coach.
            if (stock == Stock.COACH) {
                for (int i = 0; i < Layout.AREA; i++) {
                    var legacy =
                            start.above(5)
                                    .relative(back, i / Layout.WIDTH)
                                    .relative(back.getClockWise(), i % Layout.WIDTH);
                    plan.put(
                            legacy,
                            defaultBlockState()
                                    .setValue(Engine.BACK, back)
                                    .setValue(PART, 5 * Layout.AREA + i));
                }
            }
            for (var p : plan.reversed().keySet()) {
                var current = level.getBlockState(p);
                var expected = plan.get(p);
                if (p.equals(pos)) {
                    continue;
                }
                // Earlier single-door coaches still have a wall in the second leaf's cell.
                boolean oldPanel =
                        stock.passenger()
                                && expected.is(Trains.DOOR.get())
                                && current.is(this)
                                && current.getValue(Engine.BACK) == back
                                && origin(current, p).equals(start);
                boolean samePanel =
                        current.is(this)
                                && this instanceof LitEngine
                                && current.setValue(LitEngine.LIT, false) == expected;
                if (oldPanel
                        || samePanel
                        || current == expected
                        || !(expected.getBlock() instanceof Engine)
                                && (current.is(expected.getBlock())
                                        || (expected.is(Trains.DRIVER.get())
                                                        || expected.is(Trains.PASSENGER_SEAT.get()))
                                                && AllBlocks.SEATS.contains(current.getBlock())
                                        || expected.is(Trains.CONSOLE.get())
                                                && AllBlocks.TRAIN_CONTROLS.has(current)
                                        || AllBlocks.SEATS.contains(expected.getBlock())
                                                && AllBlocks.SEATS.contains(current.getBlock()))) {
                    level.removeBlock(p, false);
                }
            }
            if (!player.isCreative()) {
                popResource(
                        level,
                        pos,
                        CargoEngine.shape(
                                paint.apply(
                                        layout == null
                                                ? stock.item.get().getDefaultInstance()
                                                : layout.item()),
                                straight));
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
