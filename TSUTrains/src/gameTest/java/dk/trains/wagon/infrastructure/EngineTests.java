package dk.trains.wagon.infrastructure;

import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllFluids;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceBlockEntity;
import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceMovement;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder("tsutrains")
@PrefixGameTestTemplate(false)
public class EngineTests {
    @GameTest(template = "empty")
    public static void stationDoors(GameTestHelper h) {
        for (int row = -1; row <= 20; row++) {
            for (int col = -1; col <= 5; col++) {
                for (int y = -1; y <= 7; y++) {
                    boolean expected =
                            row >= 2 && row <= 17 && (col == 0 || col == 4) && (y == 2 || y == 3);
                    h.assertTrue(
                            Layout.allowsDoor(row, col, y) == expected,
                            "door zone " + row + "/" + col + "/" + y);
                }
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void tankerLimits(GameTestHelper h) {
        h.assertTrue(
                Layout.SPEC.maxHeightFromTrackBase() == 7 && Layout.SPEC.bodyOffset() == 1,
                "height datum");
        int allowed = 0;
        for (var face : Layout.Face.values()) {
            for (int row = -1; row <= 20; row++) {
                for (int col = -1; col <= 5; col++) {
                    for (int layer = -1; layer <= 7; layer++) {
                        boolean side =
                                (face == Layout.Face.SIDE_LOW_COLUMN && col == 0)
                                        || (face == Layout.Face.SIDE_HIGH_COLUMN && col == 4);
                        boolean expected =
                                row >= 2
                                        && row <= 17
                                        && ((side && layer >= 2 && layer <= 4)
                                                || (face == Layout.Face.ROOF
                                                        && col == 2
                                                        && layer == 5));
                        boolean actual =
                                Layout.allowsConnector(Stock.TANKER, face, row, col, layer);
                        h.assertTrue(
                                actual == expected,
                                "zone " + face + " " + row + "/" + col + "/" + layer);
                        boolean port = expected && (row - 2) % 5 == 0 && (!side || layer == 3);
                        h.assertTrue(
                                Layout.allowsConnector(Stock.BOXCAR, face, row, col, layer) == port,
                                "cargo zone");
                        if (actual) {
                            allowed++;
                        }
                    }
                }
            }
        }
        h.assertTrue(allowed == 112, "tank envelope");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void bulkInventory(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        var inv = player.getInventory();
        var sample = new ItemStack(Blocks.GLASS);
        for (int n : new int[] {1, 2, 4}) {
            var loads = new Bin.Load[n];
            for (int i = 0; i < n; i++) {
                loads[i] = new Bin.Load(Bin.TOTAL / n, sample, Bin.TOTAL / n);
            }
            int focus = n - 1;
            var menu = new BinMenu(1, inv, loads, focus, p -> true);
            h.assertTrue(menu.amount(focus) == Bin.TOTAL / n, "full count");
            var click = ClickType.PICKUP;
            menu.clicked(focus, 0, click, player);
            h.assertTrue(
                    menu.getCarried().getCount() == 64 && menu.amount(focus) == Bin.TOTAL / n - 64,
                    "pick up stack");
            menu.clicked(focus, 1, click, player);
            h.assertTrue(
                    menu.getCarried().getCount() == 63 && menu.amount(focus) == Bin.TOTAL / n - 63,
                    "one item");
            menu.clicked(focus, 0, click, player);
            menu.quickMoveStack(player, focus);
            h.assertTrue(
                    menu.amount(focus) == Bin.TOTAL / n - 64 && inv.getItem(8).getCount() == 64,
                    "withdraw");
            var renamed = sample.copy();
            renamed.set(DataComponents.CUSTOM_NAME, Component.literal("Test"));
            h.assertTrue(
                    !loads[focus].insertItem(0, renamed, false).isEmpty(), "different components");
            menu.quickMoveStack(player, n + 35);
            h.assertTrue(
                    menu.amount(focus) == Bin.TOTAL / n && inv.getItem(8).isEmpty(), "deposit");
            var ops = h.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var data = Bin.Load.CODEC.codec().encodeStart(ops, loads[focus]).getOrThrow();
            var restored = Bin.Load.CODEC.codec().parse(ops, data).getOrThrow();
            h.assertTrue(restored.getStackInSlot(0).getCount() == Bin.TOTAL / n, "mounted codec");
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void tankInventory(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        var first = new FluidTank(512000);
        var second = new FluidTank(512000);
        first.fill(new FluidStack(Fluids.LAVA, 10000), EXECUTE);
        second.fill(new FluidStack(Fluids.WATER, 32000), EXECUTE);
        var menu =
                new TankMenu(
                        1,
                        player.getInventory(),
                        new IFluidHandler[] {first, second},
                        0,
                        p -> true);
        var click = ClickType.PICKUP;
        h.assertTrue(
                menu.clickMenuButton(player, 1) && !menu.clickMenuButton(player, 2),
                "tank selection");
        menu.setCarried(new ItemStack(Items.BUCKET));
        menu.clicked(0, 0, click, player);
        h.assertTrue(
                menu.getSlot(0).getItem().is(Items.WATER_BUCKET)
                        && second.getFluidAmount() == 31000
                        && first.getFluidAmount() == 10000,
                "fill bucket");
        menu.clicked(0, 0, click, player);
        menu.clickMenuButton(player, 0);
        menu.clicked(1, 0, click, player);
        h.assertTrue(
                menu.getSlot(1).getItem().is(Items.WATER_BUCKET) && first.getFluidAmount() == 10000,
                "reject mixing");
        menu.clicked(1, 0, click, player);
        menu.clickMenuButton(player, 1);
        menu.clicked(1, 0, click, player);
        h.assertTrue(
                menu.getSlot(1).getItem().is(Items.BUCKET) && second.getFluidAmount() == 32000,
                "drain bucket");
        menu.clicked(1, 0, click, player);
        menu.setCarried(AllBlocks.FLUID_TANK.asStack());
        menu.clicked(0, 0, click, player);
        h.assertTrue(
                second.getFluidAmount()
                        == 32000 - Math.min(32000, FluidTankBlockEntity.getCapacityMultiplier()),
                "portable tank fill");
        menu.clicked(0, 0, click, player);
        menu.clicked(1, 0, click, player);
        h.assertTrue(
                second.getFluidAmount() == 32000
                        && menu.getSlot(1).getItem().is(AllBlocks.FLUID_TANK.asItem()),
                "portable tank drain");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void modular(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        int valid = 0;
        for (int bits = 0; bits < 1024; bits++) {
            var layout = new Sections(bits);
            if (!layout.valid()) {
                continue;
            }
            valid++;
            if (layout.mixed()) {
                h.assertTrue(layout.equals(Sections.of(layout.item())), "layout roundtrip");
            }
        }
        h.assertTrue(valid == 400, "standard pairs only");
        var base = new Sections(Sections.initial());
        for (var layout :
                List.of(
                        base,
                        base.cycle(0).toggle(0),
                        base.cycle(2).toggle(1),
                        base.cycle(0).toggle(0).cycle(2).toggle(1))) {
            for (Direction back : Direction.Plane.HORIZONTAL) {
                var first = h.absolutePos(new BlockPos(12, 2, 12)).relative(back, -7);
                var last = first.relative(back, 13);
                var bogey =
                        AllBlocks.SMALL_BOGEY
                                .getDefaultState()
                                .setValue(AbstractBogeyBlock.AXIS, back.getAxis());
                level.setBlockAndUpdate(first, bogey);
                level.setBlockAndUpdate(last, bogey);
                var paint = Livery.FACTORY.with(0, DyeColor.PURPLE);
                boolean straight = back.getAxis() == Direction.Axis.X;
                var stack = CargoEngine.shape(paint.apply(layout.item()), straight);
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                var ctx =
                        new UseOnContext(
                                player,
                                InteractionHand.MAIN_HAND,
                                new BlockHitResult(
                                        Vec3.atCenterOf(first), Direction.UP, first, false));
                var hit = last.relative(back.getClockWise());
                level.setBlockAndUpdate(hit, Blocks.STONE.defaultBlockState());
                h.assertTrue(
                        stack.useOn(ctx) == InteractionResult.FAIL && !stack.isEmpty(),
                        "obstruction");
                level.removeBlock(hit, false);
                h.assertTrue(
                        stack.useOn(ctx).consumesAction() && stack.isEmpty(), "mixed placement");
                var start =
                        first.relative(back, -3)
                                .relative(back.getCounterClockWise(), Layout.CENTER);
                var axis = first.relative(back, -1).above();
                h.assertTrue(
                        layout.equals(Sections.read(level, start, back, null))
                                && !layout.loaded(level, start, back),
                        "anchors");
                var cell = axis.relative(back, layout.joined(1) ? 10 : 15);
                if (Stock.BATTERY.available()) {
                    ((Battery.Store) level.getBlockEntity(cell)).set(79);
                } else {
                    ((Vessel.Tank) level.getBlockEntity(cell))
                            .getTankInventory()
                            .fill(new FluidStack(Fluids.WATER, 79), EXECUTE);
                }
                var event =
                        new BlockEvent.BreakEvent(level, start, level.getBlockState(start), player);
                NeoForge.EVENT_BUS.post(event);
                h.assertTrue(event.isCanceled(), "protect distant cargo");
                if (!Stock.BATTERY.available()) {
                    ((Vessel.Tank) level.getBlockEntity(cell))
                            .getTankInventory()
                            .drain(79, EXECUTE);
                }
                var train =
                        new CarriageContraption(back) {
                            void cycle() throws Exception {
                                h.assertTrue(
                                        assemble(level, first) && getSecondBogeyPos() != null,
                                        "mixed carriage");
                                removeBlocksFromWorld(level, BlockPos.ZERO);
                                var entity = CarriageContraptionEntity.create(level, this);
                                storageProxy = storage;
                                h.assertTrue(
                                        layout.equals(
                                                Sections.read(
                                                        level,
                                                        start.subtract(first),
                                                        back,
                                                        entity)),
                                        "moving anchors");
                                int ports = 0;
                                for (var info : getBlocks().values()) {
                                    var state = info.state();
                                    if (!state.is(Battery.port())
                                            && !state.is(Trains.CARGO_PORT.get())
                                            && !state.is(Trains.FLUID_PORT.get())) {
                                        continue;
                                    }
                                    ports++;
                                    int slot =
                                            (info.pos().getX() * back.getStepX()
                                                            + info.pos().getZ() * back.getStepZ()
                                                            + 3)
                                                    / 5;
                                    int n = layout.joined(slot / 2) ? 2 : 4;
                                    var ctx = new MovementContext(level, info, this);
                                    ScopedValue.where(CargoRoute.CONNECTING, ctx)
                                            .run(
                                                    () -> {
                                                        if (state.is(Battery.port())) {
                                                            var fe =
                                                                    Battery.route(this, () -> null);
                                                            h.assertTrue(
                                                                    fe != null
                                                                            && fe.getEnergyStored()
                                                                                    == 79
                                                                            && fe
                                                                                            .getMaxEnergyStored()
                                                                                    == TrainConfig
                                                                                                    .energy()
                                                                                            / n,
                                                                    "mixed FE");
                                                        } else if (state.is(
                                                                Trains.FLUID_PORT.get())) {
                                                            var pipe =
                                                                    CargoRoute.select(
                                                                            getStorage()
                                                                                    .getFluids());
                                                            h.assertTrue(
                                                                    pipe.getTanks() == 1
                                                                            && pipe.getTankCapacity(
                                                                                            0)
                                                                                    == TrainConfig
                                                                                                    .fluid()
                                                                                            / n,
                                                                    "mixed tank");
                                                            h.assertTrue(
                                                                    pipe.fill(
                                                                                    new FluidStack(
                                                                                            Fluids
                                                                                                    .WATER,
                                                                                            100),
                                                                                    EXECUTE)
                                                                            == 100,
                                                                    "fill mixed tank");
                                                        } else {
                                                            var items = CargoRoute.items(null);
                                                            h.assertTrue(
                                                                    items.getSlots()
                                                                            == (layout.kind(slot)
                                                                                            == 1
                                                                                    ? 1
                                                                                    : TrainConfig
                                                                                                    .slots()
                                                                                            / n),
                                                                    "mixed slots");
                                                            h.assertTrue(
                                                                    items.insertItem(
                                                                                    0,
                                                                                    new ItemStack(
                                                                                            Items
                                                                                                    .STONE),
                                                                                    false)
                                                                            .isEmpty(),
                                                                    "load");
                                                        }
                                                    });
                                }
                                h.assertTrue(ports == 12, "mixed ports");
                                addBlocksToWorld(level, new StructureTransform(first, 0, 0, 0));
                            }
                        };
                train.cycle();
                if (Stock.BATTERY.available()) {
                    var battery = (Battery.Store) level.getBlockEntity(cell);
                    h.assertTrue(
                            battery.storedEnergy() == 79
                                    && battery.capacity()
                                            == TrainConfig.energy() / (layout.joined(1) ? 2 : 4),
                            "charge");
                    battery.set(0);
                }
                for (int i = 0; i < 4; i += layout.joined(i / 2) ? 2 : 1) {
                    var be = level.getBlockEntity(axis.relative(back, i * 5));
                    int expected = layout.joined(i / 2) ? 6 : 3;
                    if (be instanceof Vessel.Tank t) {
                        h.assertTrue(
                                t.getTankInventory().drain(1000, EXECUTE).getAmount()
                                        == expected * 100,
                                "fluid return");
                    }
                    if (be instanceof Bin.Store b) {
                        h.assertTrue(
                                b.load.extractItem(0, 64, false).getCount() == expected,
                                "bulk return");
                    }
                    if (be instanceof Goods.Store g) {
                        h.assertTrue(
                                g.load.extractItem(0, 64, false).getCount() == expected,
                                "goods return");
                    }
                }
                h.assertTrue(!layout.loaded(level, start, back), "empty after return");
                var state = level.getBlockState(hit);
                state.getBlock().playerWillDestroy(level, hit, state, player);
                level.removeBlock(hit, false);
                var drops =
                        level.getEntitiesOfClass(
                                ItemEntity.class,
                                new AABB(hit).inflate(1),
                                item -> layout.equals(Sections.of(item.getItem())));
                h.assertTrue(
                        drops.size() == 1
                                && CargoEngine.straight(drops.getFirst().getItem()) == straight
                                && Livery.of(drops.getFirst().getItem()).equals(paint),
                        "mixed drop");
                drops.forEach(Entity::discard);
                for (var p : train.getBlocks().keySet()) {
                    var world = p.offset(first);
                    if (!world.equals(first) && !world.equals(last)) {
                        h.assertTrue(level.isEmptyBlock(world), "leftover " + p);
                    }
                }
                h.assertTrue(
                        level.getBlockState(first) == bogey && level.getBlockState(last) == bogey,
                        "mixed bogeys");
                level.removeBlock(first, false);
                level.removeBlock(last, false);
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void locomotive(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        for (var stock : Stock.values()) {
            if (stock.available()) {
                for (int paint = 0; paint < 16; paint++) {
                    for (int span : new int[] {13}) {
                        for (Direction back : Direction.Plane.HORIZONTAL) {
                            var first = h.absolutePos(new BlockPos(12, 2, 12)).relative(back, -7);
                            var last = first.relative(back, span);
                            var row18 = first.relative(back, 14);
                            var bogey =
                                    AllBlocks.SMALL_BOGEY
                                            .getDefaultState()
                                            .setValue(AbstractBogeyBlock.AXIS, back.getAxis());
                            level.setBlockAndUpdate(first, bogey);
                            level.setBlockAndUpdate(last, bogey);
                            var livery = Livery.FACTORY;
                            for (int i = 0; i < Livery.channels(stock); i++) {
                                livery =
                                        livery.with(
                                                i,
                                                DyeColor.byName(
                                                        Layout.SPEC
                                                                .paintOrder()
                                                                .get((paint + 3 * i) % 16),
                                                        null));
                            }
                            boolean straight = stock.cargo() && back.getAxis() == Direction.Axis.X;
                            var stack =
                                    CargoEngine.shape(
                                            livery.apply(stock.item.get().getDefaultInstance()),
                                            straight);
                            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                            var hit =
                                    new BlockHitResult(
                                            Vec3.atCenterOf(first), Direction.UP, first, false);
                            var ctx = new UseOnContext(player, InteractionHand.MAIN_HAND, hit);
                            var roof =
                                    last.relative(back.getClockWise())
                                            .above(
                                                    stock.passenger() || stock.powered()
                                                            ? stock.top
                                                            : 0);
                            level.setBlockAndUpdate(roof, Blocks.STONE.defaultBlockState());
                            h.assertTrue(
                                    stack.useOn(ctx) == InteractionResult.FAIL
                                            && !stack.isEmpty()
                                            && level.isEmptyBlock(first.above()),
                                    "roof obstruction");
                            level.removeBlock(roof, false);
                            h.assertTrue(
                                    stack.useOn(ctx).consumesAction() && stack.isEmpty(),
                                    "locomotive placement");
                            if (stock.powered() && stock.lowRoofSeries()) {
                                var chair =
                                        row18.relative(back, stock.profile.driver() - 17).above(2);
                                var state = level.getBlockState(chair);
                                h.assertTrue(
                                        state.is(Trains.DRIVER.get())
                                                && state.getValue(CabConsole.FACING) == back
                                                && Engine.mounted(
                                                        level.getBlockState(chair.below()), state),
                                        "driver chair");
                            }
                            var anchor =
                                    row18.relative(back, -17)
                                            .relative(
                                                    back.getClockWise(),
                                                    Layout.SPEC.renderColumn() - Layout.CENTER);
                            for (int row = 0; row < Layout.LENGTH; row++) {
                                var cell = level.getBlockState(anchor.relative(back, row));
                                h.assertTrue(
                                        (straight
                                                        ? cell.is(stock.straight.get())
                                                                && cell.getValue(CargoEngine.COLOR)
                                                                        == livery.index(row)
                                                        : cell.is(stock.block.get())
                                                                && cell.getValue(Engine.PART)
                                                                        == Engine.section(
                                                                                row,
                                                                                livery.index(row)))
                                                && Engine.cell(cell) == Engine.section(row, 0),
                                        "paint anchor " + row);
                            }
                            if (stock.passenger()) {
                                var crown = row18.relative(back, -7).above(stock.top);
                                var state = level.getBlockState(crown);
                                h.assertTrue(
                                        state.is(stock.block.get())
                                                && state.getCollisionShape(level, crown)
                                                                .max(Direction.Axis.Y)
                                                        == (stock.lowRoofSeries() ? 13 / 16d : 1),
                                        "passenger crown height");
                            }
                            if (stock.passenger() && stock.lowRoofSeries()) {
                                for (int r = stock.profile.seatRows().getFirst();
                                        r <= stock.profile.seatRows().getLast();
                                        r++) {
                                    for (Direction wall :
                                            new Direction[] {
                                                back.getClockWise(), back.getCounterClockWise()
                                            }) {
                                        var chair =
                                                row18.relative(back, r - 17).above().relative(wall);
                                        var state = level.getBlockState(chair);
                                        int offset = r - (stock.powered() ? 8 : 5);
                                        if (offset < 0
                                                || offset % 4 >= 2
                                                || stock.powered() && r > 13) {
                                            h.assertTrue(state.isAir(), "legroom " + r);
                                        } else {
                                            h.assertTrue(
                                                    state.is(Trains.PASSENGER_SEAT.get())
                                                            && state.getValue(PassengerSeat.BACK)
                                                                    == (offset % 4 == 0
                                                                            ? back
                                                                            : back.getOpposite())
                                                            && Engine.mounted(
                                                                    level.getBlockState(
                                                                            chair.below()),
                                                                    state),
                                                    "seat " + r + " " + wall);
                                        }
                                        h.assertTrue(
                                                level.isEmptyBlock(
                                                        chair.relative(wall.getOpposite())),
                                                "aisle " + r);
                                    }
                                }
                            }
                            for (var pivot : new BlockPos[] {first, last}) {
                                h.assertTrue(level.getBlockState(pivot) == bogey, "bogey replaced");
                                for (int side : new int[] {-1, 1}) {
                                    h.assertTrue(
                                            level.getBlockState(
                                                                            pivot.relative(
                                                                                    back
                                                                                            .getClockWise(),
                                                                                    side))
                                                                    .getBlock()
                                                            instanceof Engine panel
                                                    && panel.stock == stock,
                                            "floor beside bogey");
                                }
                            }
                            for (int row : stock.profile.doors()) {
                                for (int side : new int[] {-2, 2}) {
                                    var door =
                                            row18.relative(back, row - 17)
                                                    .above()
                                                    .relative(back.getClockWise(), side);
                                    h.assertTrue(
                                            level.getBlockState(door.below()).is(stock.block.get())
                                                    && level.getBlockState(door)
                                                            .is(Trains.DOOR.get())
                                                    && level.getBlockState(door.above())
                                                            .is(Trains.DOOR.get()),
                                            "station threshold");
                                    var panel = level.getBlockState(door);
                                    h.assertTrue(
                                            panel.getValue(IntegratedDoor.PAINT)
                                                            .getName()
                                                            .equals(
                                                                    Layout.SPEC
                                                                            .paintOrder()
                                                                            .get(paint))
                                                    && panel.getValue(IntegratedDoor.SERIES)
                                                            == stock.lowRoofSeries()
                                                    && level.getBlockState(door.above())
                                                                    .getValue(IntegratedDoor.SERIES)
                                                            == stock.lowRoofSeries(),
                                            "door trim " + stock);
                                    if (stock.lowRoofSeries()) {
                                        var facing = panel.getValue(DoorBlock.FACING);
                                        var shape = panel.getCollisionShape(level, door);
                                        var axis = facing.getAxis();
                                        double inset =
                                                facing.getAxisDirection()
                                                                == Direction.AxisDirection.POSITIVE
                                                        ? shape.min(axis)
                                                        : 1 - shape.max(axis);
                                        h.assertTrue(inset == 2 / 16d, "door offset " + stock);
                                    }
                                    var click =
                                            new BlockHitResult(
                                                    Vec3.atCenterOf(door),
                                                    Direction.UP,
                                                    door,
                                                    false);
                                    for (boolean open : new boolean[] {true, false}) {
                                        level.getBlockState(door)
                                                .useWithoutItem(level, player, click);
                                        h.assertTrue(
                                                level.getBlockState(door.above())
                                                                .getValue(DoorBlock.OPEN)
                                                        == open,
                                                "door");
                                        if (stock.passenger()) {
                                            var partner =
                                                    door.relative(
                                                            back, stock.door(row + 1, 0) ? 1 : -1);
                                            h.assertTrue(
                                                    level.getBlockState(partner)
                                                                    .getValue(DoorBlock.HINGE)
                                                            != level.getBlockState(door)
                                                                    .getValue(DoorBlock.HINGE),
                                                    "opposite hinges");
                                            h.assertTrue(
                                                    level.getBlockState(partner)
                                                                            .getValue(
                                                                                    DoorBlock.OPEN)
                                                                    == open
                                                            && level.getBlockState(partner.above())
                                                                            .getValue(
                                                                                    DoorBlock.OPEN)
                                                                    == open,
                                                    "paired opening");
                                        }
                                    }
                                }
                            }
                            if (stock == Stock.TRAM) {
                                for (int col = -1; col <= 1; col++) {
                                    for (int y = 1; y <= 2; y++) {
                                        h.assertTrue(
                                                level.isEmptyBlock(
                                                        row18.relative(back, -14)
                                                                .relative(back.getClockWise(), col)
                                                                .above(y)),
                                                "tram cross aisle");
                                    }
                                }
                                for (int r = 0; r < stock.profile.partition(); r++) {
                                    for (int side : new int[] {-2, 2}) {
                                        for (int dy = 1; dy <= 2; dy++) {
                                            h.assertTrue(
                                                    level.getBlockState(
                                                                    row18.relative(back, r - 17)
                                                                            .relative(
                                                                                    back
                                                                                            .getClockWise(),
                                                                                    side)
                                                                            .above(dy))
                                                            .is(stock.block.get()),
                                                    "closed cab sides");
                                        }
                                    }
                                }
                                var leaf =
                                        row18.relative(back, stock.profile.partition() - 17)
                                                .above();
                                for (int side : new int[] {-1, 1}) {
                                    var jamb = leaf.relative(back.getClockWise(), side);
                                    for (int dy = 0; dy < 3; dy++) {
                                        h.assertTrue(
                                                level.getBlockState(jamb.above(dy))
                                                        .is(stock.block.get()),
                                                "partition");
                                    }
                                }
                                for (boolean open : new boolean[] {true, false}) {
                                    var doorState = level.getBlockState(leaf);
                                    h.assertTrue(
                                            doorState.is(Trains.SERVICE.get()), "service door");
                                    doorState.useWithoutItem(
                                            level,
                                            player,
                                            new BlockHitResult(
                                                    Vec3.atCenterOf(leaf),
                                                    Direction.UP,
                                                    leaf,
                                                    false));
                                    h.assertTrue(
                                            level.getBlockState(leaf.above())
                                                            .getValue(DoorBlock.OPEN)
                                                    == open,
                                            "manual opening");
                                }
                                for (int row = 5; row <= 18; row++) {
                                    for (int y = 1; y <= 2; y++) {
                                        h.assertTrue(
                                                level.isEmptyBlock(
                                                        row18.relative(back, row - 17).above(y)),
                                                "tram aisle");
                                    }
                                }
                            }
                            final int testPaint = paint;
                            var bodyAnchor = anchor;
                            var train =
                                    new CarriageContraption(back) {
                                        void checkRemoval(boolean blocked) {
                                            var event =
                                                    new BlockEvent.BreakEvent(
                                                            level,
                                                            roof,
                                                            level.getBlockState(roof),
                                                            player);
                                            NeoForge.EVENT_BUS.post(event);
                                            h.assertTrue(
                                                    event.isCanceled() == blocked,
                                                    "removal protection "
                                                            + stock
                                                            + " blocked="
                                                            + blocked);
                                        }

                                        void remount() throws Exception {
                                            checkRemoval(true);
                                            var next =
                                                    new CarriageContraption(back) {
                                                        void cycle() throws Exception {
                                                            h.assertTrue(
                                                                    assemble(level, first),
                                                                    "reassembly " + stock);
                                                            removeBlocksFromWorld(
                                                                    level, BlockPos.ZERO);
                                                            CarriageContraptionEntity.create(
                                                                    level, this);
                                                            storageProxy = storage;
                                                            addBlocksToWorld(
                                                                    level,
                                                                    new StructureTransform(
                                                                            first, 0, 0, 0));
                                                        }
                                                    };
                                            next.cycle();
                                            checkRemoval(true);
                                        }

                                        void testCargo() throws Exception {
                                            // A real carriage supplies this proxy when the entity
                                            // is created.
                                            removeBlocksFromWorld(level, BlockPos.ZERO);
                                            var carriage =
                                                    CarriageContraptionEntity.create(level, this);
                                            storageProxy = storage;
                                            if (stock.battery()) {
                                                int[] expected =
                                                        FeCheck.run(h, this, first, stock, back);
                                                addBlocksToWorld(
                                                        level,
                                                        new StructureTransform(first, 0, 0, 0));
                                                remount();
                                                for (int i = 0; i < expected.length; i++) {
                                                    var p =
                                                            first.relative(
                                                                            back,
                                                                            i
                                                                                            * Layout
                                                                                                    .LENGTH
                                                                                            / stock
                                                                                                    .cells()
                                                                                    - 1)
                                                                    .above();
                                                    var store =
                                                            (Battery.Store) level.getBlockEntity(p);
                                                    h.assertTrue(
                                                            store != null
                                                                    && store.storedEnergy()
                                                                            == expected[i],
                                                            "FE remount " + i);
                                                    store.set(0);
                                                }
                                                checkRemoval(false);
                                                return;
                                            }
                                            if (stock.tanker()) {
                                                var fluids = getStorage().getFluids();
                                                h.assertTrue(
                                                        fluids.getTanks() == Cargo.vessels(stock),
                                                        "tank count " + fluids.getTanks());
                                                h.assertTrue(
                                                        fluids.fill(
                                                                        new FluidStack(
                                                                                Fluids.WATER,
                                                                                TrainConfig.fluid()
                                                                                        + 1),
                                                                        EXECUTE)
                                                                == TrainConfig.fluid(),
                                                        "full capacity");
                                                var firstTank =
                                                        fluids.storages.values().iterator().next();
                                                int full = firstTank.getTankCapacity(0);
                                                ((TankLimit) firstTank).tsu$setCapacity(full - 1);
                                                h.assertTrue(
                                                        firstTank.fill(
                                                                                new FluidStack(
                                                                                        Fluids
                                                                                                .WATER,
                                                                                        100),
                                                                                EXECUTE)
                                                                        == 0
                                                                && firstTank
                                                                                .getFluidInTank(0)
                                                                                .getAmount()
                                                                        == full,
                                                        "mounted overflow");
                                                CargoRoute.refresh(this);
                                                h.assertTrue(
                                                        firstTank.getTankCapacity(0) == full,
                                                        "mounted resize");
                                                h.assertTrue(
                                                        fluids.drain(
                                                                                new FluidStack(
                                                                                        Fluids
                                                                                                .WATER,
                                                                                        TrainConfig
                                                                                                .fluid()),
                                                                                EXECUTE)
                                                                        .getAmount()
                                                                == TrainConfig.fluid(),
                                                        "empty after full load");
                                                h.assertTrue(
                                                        fluids.getTankCapacity(0)
                                                                        * Cargo.vessels(stock)
                                                                == TrainConfig.fluid(),
                                                        "capacity");
                                            }
                                            var items = getStorage().getAllItems();
                                            h.assertTrue(
                                                    stock.tanker()
                                                            || items.getSlots()
                                                                    == (stock.goods()
                                                                            ? TrainConfig.slots()
                                                                            : stock.bins()),
                                                    "mounted slots " + items.getSlots());
                                            int count = 0;
                                            for (int i = 0; i < items.getSlots(); i++) {
                                                count += items.getStackInSlot(i).getCount();
                                            }
                                            h.assertTrue(count == 0, "initial load");
                                            var stations = new ArrayList<BlockPos>();
                                            for (var info : getBlocks().values()) {
                                                if (!info.state()
                                                        .is(
                                                                (stock.tanker()
                                                                                ? Trains.FLUID_PORT
                                                                                : Trains.CARGO_PORT)
                                                                        .get())) {
                                                    continue;
                                                }
                                                var dir =
                                                        info.state()
                                                                .getValue(DirectionalBlock.FACING);
                                                var origin = first.offset(info.pos());
                                                var p = origin.relative(dir, 2);
                                                stations.add(p);
                                                level.setBlockAndUpdate(
                                                        p,
                                                        (stock.tanker()
                                                                        ? AllBlocks
                                                                                .PORTABLE_FLUID_INTERFACE
                                                                        : AllBlocks
                                                                                .PORTABLE_STORAGE_INTERFACE)
                                                                .getDefaultState()
                                                                .setValue(
                                                                        DirectionalBlock.FACING,
                                                                        dir.getOpposite()));
                                                var port =
                                                        (PortableStorageInterfaceBlockEntity)
                                                                level.getBlockEntity(p);
                                                var movement =
                                                        new PortableStorageInterfaceMovement();
                                                var context =
                                                        new MovementContext(level, info, this);
                                                context.motion = Vec3.ZERO;
                                                context.position =
                                                        Vec3.atCenterOf(origin)
                                                                .add(
                                                                        movement
                                                                                .getActiveAreaOffset(
                                                                                        context));
                                                movement.visitNewPosition(
                                                        context,
                                                        BlockPos.containing(context.position));
                                                for (int tick = 0;
                                                        tick < 6 && !port.canTransfer();
                                                        tick++) {
                                                    port.tick();
                                                }
                                                if (stock.tanker()) {
                                                    var pipe =
                                                            level.getCapability(
                                                                    Capabilities.FluidHandler.BLOCK,
                                                                    p,
                                                                    dir);
                                                    int n = Cargo.vessels(stock);
                                                    var delta = origin.subtract(bodyAnchor);
                                                    int row =
                                                            delta.getX() * back.getStepX()
                                                                    + delta.getZ()
                                                                            * back.getStepZ();
                                                    int index = row / (20 / n);
                                                    h.assertTrue(
                                                            port.canTransfer()
                                                                    && pipe != null
                                                                    && pipe.getTanks() == 1
                                                                    && pipe.getTankCapacity(0)
                                                                            == TrainConfig.fluid()
                                                                                    / n,
                                                            "fluid connection "
                                                                    + dir
                                                                    + " row "
                                                                    + row);
                                                    Fluid[] types = {
                                                        Fluids.WATER,
                                                        Fluids.LAVA,
                                                        AllFluids.HONEY.getSource(),
                                                        AllFluids.CHOCOLATE.getSource()
                                                    };
                                                    int amount =
                                                            new int[] {3000, 2000, 1000, 1500}
                                                                    [index];
                                                    var sampleFluid =
                                                            new FluidStack(types[index], amount);
                                                    var expectedPos =
                                                            bodyAnchor
                                                                    .relative(
                                                                            back,
                                                                            index * (20 / n) + 2)
                                                                    .relative(
                                                                            back.getClockWise(),
                                                                            Layout.CENTER
                                                                                    - Layout.SPEC
                                                                                            .renderColumn())
                                                                    .above()
                                                                    .subtract(first);
                                                    var actual =
                                                            getStorage()
                                                                    .getFluids()
                                                                    .storages
                                                                    .get(expectedPos);
                                                    h.assertTrue(
                                                            actual != null,
                                                            "missing vessel " + expectedPos);
                                                    if (actual.getFluidInTank(0).isEmpty()) {
                                                        h.assertTrue(
                                                                pipe.fill(sampleFluid, EXECUTE)
                                                                        == amount,
                                                                "initial fill " + row);
                                                    }
                                                    h.assertTrue(
                                                            actual.getFluidInTank(0).getAmount()
                                                                            == amount
                                                                    && actual.getFluidInTank(0)
                                                                                    .getFluid()
                                                                            == types[index],
                                                            "wrong vessel " + row);
                                                    h.assertTrue(
                                                            pipe.fill(
                                                                            new FluidStack(
                                                                                    types[index],
                                                                                    TrainConfig
                                                                                            .fluid()),
                                                                            IFluidHandler
                                                                                    .FluidAction
                                                                                    .SIMULATE)
                                                                    == TrainConfig.fluid() / n
                                                                            - amount,
                                                            "overflow into neighbour " + row);
                                                    var other =
                                                            new FluidStack(
                                                                    types[(index + 1) % 4], 500);
                                                    h.assertTrue(
                                                            pipe.fill(other, EXECUTE) == 0
                                                                    && pipe.drain(other, EXECUTE)
                                                                            .isEmpty(),
                                                            "leak " + row);
                                                    var drained = pipe.drain(500, EXECUTE);
                                                    h.assertTrue(
                                                            drained.getAmount() == 500
                                                                    && drained.getFluid()
                                                                            == types[index]
                                                                    && actual.getFluidInTank(0)
                                                                                    .getAmount()
                                                                            == amount - 500,
                                                            "selective drain " + row);
                                                    h.assertTrue(
                                                            pipe.fill(drained, EXECUTE) == 500,
                                                            "refill");
                                                    continue;
                                                }
                                                var handler =
                                                        level.getCapability(
                                                                Capabilities.ItemHandler.BLOCK,
                                                                p,
                                                                dir);
                                                int n = stock.bins(),
                                                        limit = TrainConfig.bulk() / n;
                                                var delta = origin.subtract(bodyAnchor);
                                                int row =
                                                        delta.getX() * back.getStepX()
                                                                + delta.getZ() * back.getStepZ();
                                                int index = row / (20 / n);
                                                if (stock.goods()) {
                                                    var expectedPos =
                                                            bodyAnchor
                                                                    .relative(
                                                                            back,
                                                                            index * (20 / n) + 2)
                                                                    .relative(
                                                                            back.getClockWise(),
                                                                            Layout.CENTER
                                                                                    - Layout.SPEC
                                                                                            .renderColumn())
                                                                    .above()
                                                                    .subtract(first);
                                                    var hold =
                                                            (Goods.Load)
                                                                    getStorage()
                                                                            .getAllItemStorages()
                                                                            .get(expectedPos);
                                                    int last = TrainConfig.slots() / n - 1;
                                                    h.assertTrue(
                                                            port.canTransfer()
                                                                    && handler != null
                                                                    && handler.getSlots()
                                                                            == last + 1
                                                                    && hold != null,
                                                            "goods port " + row);
                                                    var material =
                                                            new ItemStack(
                                                                    Blocks.GOLD_BLOCK, index + 1);
                                                    var tool = new ItemStack(Items.IRON_PICKAXE);
                                                    tool.setDamageValue(10 + index);
                                                    if (hold.getStackInSlot(0).isEmpty()) {
                                                        h.assertTrue(
                                                                handler.insertItem(
                                                                                        0, material,
                                                                                        true)
                                                                                .isEmpty()
                                                                        && hold.groups() == 0,
                                                                "simulate goods");
                                                        h.assertTrue(
                                                                handler.insertItem(
                                                                                        0, material,
                                                                                        false)
                                                                                .isEmpty()
                                                                        && handler.insertItem(
                                                                                        last, tool,
                                                                                        false)
                                                                                .isEmpty(),
                                                                "load mixed");
                                                        h.assertTrue(
                                                                handler.insertItem(
                                                                                        last, tool,
                                                                                        false)
                                                                                .getCount()
                                                                        == 1,
                                                                "tool overflow");
                                                        for (int j = 1;
                                                                j <= TrainConfig.slots() / 32;
                                                                j++) {
                                                            handler.insertItem(
                                                                    j,
                                                                    new ItemStack(Blocks.GLASS, 64),
                                                                    false);
                                                        }
                                                    }
                                                    h.assertTrue(
                                                            hold.groups() == 2
                                                                    && handler.getStackInSlot(0)
                                                                                    .getCount()
                                                                            == index + 1
                                                                    && handler.getStackInSlot(last)
                                                                                    .getDamageValue()
                                                                            == 10 + index,
                                                            "wrong cargo section " + index);
                                                    h.assertTrue(
                                                            handler.extractItem(1, 64, false)
                                                                                    .getCount()
                                                                            == 64
                                                                    && handler.insertItem(
                                                                                    1,
                                                                                    new ItemStack(
                                                                                            Blocks
                                                                                                    .GLASS,
                                                                                            64),
                                                                                    false)
                                                                            .isEmpty(),
                                                            "goods exchange");
                                                    continue;
                                                }
                                                h.assertTrue(
                                                        port.canTransfer()
                                                                && handler != null
                                                                && handler.getSlots() == 1
                                                                && handler.getSlotLimit(0) == limit,
                                                        "station access " + row);
                                                var expectedPos =
                                                        bodyAnchor
                                                                .relative(
                                                                        back, index * (20 / n) + 2)
                                                                .relative(
                                                                        back.getClockWise(),
                                                                        Layout.CENTER
                                                                                - Layout.SPEC
                                                                                        .renderColumn())
                                                                .above()
                                                                .subtract(first);
                                                var actual =
                                                        getStorage()
                                                                .getAllItemStorages()
                                                                .get(expectedPos);
                                                var types =
                                                        new Block[] {
                                                            Blocks.GOLD_BLOCK,
                                                            Blocks.DIAMOND_BLOCK,
                                                            Blocks.STONE,
                                                            Blocks.GLASS
                                                        };
                                                var stack = new ItemStack(types[index], 64);
                                                if (actual.getStackInSlot(0).isEmpty()) {
                                                    h.assertTrue(
                                                            handler.insertItem(0, stack, true)
                                                                            .isEmpty()
                                                                    && actual.getStackInSlot(0)
                                                                            .isEmpty(),
                                                            "simulation");
                                                    for (int i = 0; i < limit / 64; i++) {
                                                        h.assertTrue(
                                                                handler.insertItem(0, stack, false)
                                                                        .isEmpty(),
                                                                "bulk fill " + row);
                                                    }
                                                }
                                                h.assertTrue(
                                                        actual.getStackInSlot(0).getCount() == limit
                                                                && actual.getStackInSlot(0)
                                                                        .is(stack.getItem()),
                                                        "wrong compartment " + row);
                                                h.assertTrue(
                                                        handler.insertItem(0, stack, false)
                                                                        .getCount()
                                                                == 64,
                                                        "overflow " + row);
                                                h.assertTrue(
                                                        handler.extractItem(0, 1000, false)
                                                                                .getCount()
                                                                        == 64
                                                                && actual.getStackInSlot(0)
                                                                                .getCount()
                                                                        == limit - 64,
                                                        "bulk drain");
                                                h.assertTrue(
                                                        handler.insertItem(
                                                                                0,
                                                                                new ItemStack(
                                                                                        types[
                                                                                                (index
                                                                                                                + 1)
                                                                                                        % 4],
                                                                                        64),
                                                                                false)
                                                                        .getCount()
                                                                == 64,
                                                        "mixed items");
                                                h.assertTrue(
                                                        handler.insertItem(0, stack, false)
                                                                .isEmpty(),
                                                        "refill");
                                            }
                                            stations.forEach(p -> level.removeBlock(p, false));
                                            if (stock.tanker()) {
                                                h.assertTrue(
                                                        stations.size() == 12, "fluid port count");
                                                addBlocksToWorld(
                                                        level,
                                                        new StructureTransform(first, 0, 0, 0));
                                                h.assertTrue(
                                                        Cargo.loaded(
                                                                level,
                                                                level.getBlockState(
                                                                        first.relative(
                                                                                back
                                                                                        .getClockWise())),
                                                                first.relative(
                                                                        back.getClockWise())),
                                                        "loaded protection");
                                                remount();
                                                int water = 0, lava = 0, honey = 0, chocolate = 0;
                                                for (var local : getBlocks().keySet()) {
                                                    if (level.getBlockEntity(first.offset(local))
                                                            instanceof FluidTankBlockEntity tank) {
                                                        var contents =
                                                                tank.getTankInventory()
                                                                        .drain(
                                                                                Integer.MAX_VALUE,
                                                                                EXECUTE);
                                                        if (contents.getFluid() == Fluids.WATER) {
                                                            water += contents.getAmount();
                                                        }
                                                        if (contents.getFluid() == Fluids.LAVA) {
                                                            lava += contents.getAmount();
                                                        }
                                                        if (contents.getFluid()
                                                                == AllFluids.HONEY.getSource()) {
                                                            honey += contents.getAmount();
                                                        }
                                                        if (contents.getFluid()
                                                                == AllFluids.CHOCOLATE
                                                                        .getSource()) {
                                                            chocolate += contents.getAmount();
                                                        }
                                                    }
                                                }
                                                h.assertTrue(
                                                        water == 3000
                                                                && lava
                                                                        == (Cargo.vessels(stock)
                                                                                        == 1
                                                                                ? 0
                                                                                : 2000)
                                                                && (Cargo.vessels(stock) != 4
                                                                        || honey == 1000
                                                                                && chocolate
                                                                                        == 1500),
                                                        "restored water="
                                                                + water
                                                                + " lava="
                                                                + lava);
                                                return;
                                            }
                                            h.assertTrue(stations.size() == 12, "item ports");
                                            addBlocksToWorld(
                                                    level, new StructureTransform(first, 0, 0, 0));
                                            remount();
                                            var body = level.getBlockState(bodyAnchor);
                                            if (stock.goods()) {
                                                h.assertTrue(
                                                        Goods.loaded(
                                                                level, body, bodyAnchor, stock),
                                                        "goods protection");
                                                var loads = new Goods.Load[stock.bins()];
                                                for (int i = 0; i < loads.length; i++) {
                                                    var store =
                                                            (Goods.Store)
                                                                    level.getBlockEntity(
                                                                            Bin.position(
                                                                                    body,
                                                                                    bodyAnchor,
                                                                                    stock,
                                                                                    i));
                                                    var hold = loads[i] = store.load;
                                                    h.assertTrue(
                                                            store.visibleGroups() == 2
                                                                    && hold.getStackInSlot(0)
                                                                                    .getCount()
                                                                            == i + 1
                                                                    && hold.getStackInSlot(
                                                                                            hold
                                                                                                            .getSlots()
                                                                                                    - 1)
                                                                                    .getDamageValue()
                                                                            == 10 + i
                                                                    && hold.contents().size()
                                                                            == TrainConfig.slots()
                                                                                            / 32
                                                                                    + 2,
                                                            "restored goods " + i);
                                                    var ops =
                                                            level.registryAccess()
                                                                    .createSerializationContext(
                                                                            NbtOps.INSTANCE);
                                                    var codec = Goods.Load.CODEC.codec();
                                                    var decoded =
                                                            codec.parse(
                                                                            ops,
                                                                            codec.encodeStart(
                                                                                            ops,
                                                                                            hold)
                                                                                    .getOrThrow())
                                                                    .getOrThrow();
                                                    h.assertTrue(
                                                            decoded.getStackInSlot(
                                                                                            hold
                                                                                                            .getSlots()
                                                                                                    - 1)
                                                                                    .getDamageValue()
                                                                            == 10 + i
                                                                    && decoded.groups() == 2,
                                                            "mounted save");
                                                }
                                                if (testPaint == 0) {
                                                    var menu =
                                                            new GoodsMenu(
                                                                    1,
                                                                    player.getInventory(),
                                                                    loads,
                                                                    0,
                                                                    p -> true);
                                                    for (int i = 0; i < loads.length; i++) {
                                                        h.assertTrue(
                                                                menu.clickMenuButton(player, i),
                                                                "change section");
                                                        h.assertTrue(
                                                                menu.clickMenuButton(
                                                                                player,
                                                                                GoodsMenu.SORT)
                                                                        && loads[i].contents()
                                                                                        .size()
                                                                                == TrainConfig
                                                                                                        .slots()
                                                                                                / 32
                                                                                        + 2,
                                                                "sort");
                                                        h.assertTrue(
                                                                loads[i].contents().stream()
                                                                        .anyMatch(
                                                                                e ->
                                                                                        isDamaged(
                                                                                                e
                                                                                                        .stack())),
                                                                "lost tool");
                                                    }
                                                }
                                                for (var hold : loads) {
                                                    for (var e : hold.contents()) {
                                                        hold.extractItem(e.slot(), 64, false);
                                                    }
                                                }
                                                checkRemoval(false);
                                                System.out.println(
                                                        "GOODS OK "
                                                                + stock
                                                                + " "
                                                                + back
                                                                + " 12 ports");
                                                return;
                                            }
                                            h.assertTrue(
                                                    Bin.loaded(level, body, bodyAnchor, stock),
                                                    "loaded protection");
                                            for (int i = 0; i < stock.bins(); i++) {
                                                var store =
                                                        (Bin.Store)
                                                                level.getBlockEntity(
                                                                        Bin.position(
                                                                                body,
                                                                                bodyAnchor,
                                                                                stock,
                                                                                i));
                                                checkRemoval(true);
                                                var expected =
                                                        new Block[] {
                                                            Blocks.GOLD_BLOCK,
                                                            Blocks.DIAMOND_BLOCK,
                                                            Blocks.STONE,
                                                            Blocks.GLASS
                                                        };
                                                h.assertTrue(
                                                        store.load
                                                                        .getStackInSlot(0)
                                                                        .is(expected[i].asItem())
                                                                && store.load
                                                                                .getStackInSlot(0)
                                                                                .getCount()
                                                                        == TrainConfig.bulk()
                                                                                / stock.bins(),
                                                        "restored cargo");
                                                store.load.setStackInSlot(0, ItemStack.EMPTY);
                                            }
                                        }
                                    };
                            if (stock.freight() && !stock.goods()) {
                                int length = Layout.LENGTH / stock.bins();
                                for (int row = 0; row < Layout.LENGTH; row++) {
                                    for (var side :
                                            new Direction[] {
                                                back.getClockWise(), back.getCounterClockWise()
                                            }) {
                                        var p =
                                                row18.relative(back, row + 1 - 18)
                                                        .above(3)
                                                        .relative(side, 2);
                                        h.assertTrue(
                                                level.getBlockState(p).is(Trains.GAUGE.get())
                                                        == (row % 5 == 2),
                                                "display position "
                                                        + stock.id
                                                        + " "
                                                        + side
                                                        + " row "
                                                        + row);
                                        if (row % 5 == 2) {
                                            boolean low = side == back.getCounterClockWise();
                                            int fromLeft = low ? Layout.LENGTH - 1 - row : row;
                                            h.assertTrue(
                                                    Cargo.showsCount(
                                                                    stock,
                                                                    row,
                                                                    low ? 0 : Layout.WIDTH - 1)
                                                            == (fromLeft % length < 5),
                                                    "count position "
                                                            + stock.id
                                                            + " "
                                                            + side
                                                            + " row "
                                                            + row);
                                        }
                                    }
                                }
                            }
                            h.assertTrue(
                                    train.assemble(level, first)
                                            && train.getSecondBogeyPos() != null,
                                    "assembly");
                            int headlights = 0, markers = 0, ceiling = 0;
                            for (var info : train.getBlocks().values()) {
                                if (info.state().is(stock.block.get())) {
                                    var lamp = info.state();
                                    if (lamp.hasProperty(LitEngine.LIT)) {
                                        h.assertTrue(
                                                lamp.setValue(LitEngine.LIT, false)
                                                                .getLightEmission()
                                                        <= 8,
                                                "daylight " + stock);
                                        lamp = lamp.setValue(LitEngine.LIT, true);
                                    }
                                    switch (lamp.getLightEmission()) {
                                        case 15 -> headlights++;
                                        case 8 -> markers++;
                                        case 12, 14 -> ceiling++;
                                    }
                                }
                            }
                            h.assertTrue(
                                    headlights == (stock.powered() ? 2 : 0),
                                    "headlights " + stock + " " + headlights);
                            h.assertTrue(
                                    markers == (stock == Stock.COACH ? 4 : stock.powered() ? 2 : 0),
                                    "markers " + stock + " " + markers);
                            h.assertTrue(
                                    ceiling
                                            == (stock.passenger()
                                                    ? 7
                                                    : stock == Stock.FRONT_DIESEL
                                                            ? 2
                                                            : stock == Stock.DIESEL ? 3 : 0),
                                    "ceiling and upper light " + stock + " " + ceiling);
                            if (stock.tanker()) {
                                h.assertTrue(
                                        train.getBlocks().values().stream()
                                                        .filter(
                                                                b ->
                                                                        b.state()
                                                                                .is(
                                                                                        Trains.GAUGE
                                                                                                .get()))
                                                        .count()
                                                == 8,
                                        "gauges");
                                train.testCargo();
                            }
                            if (stock.battery()) {
                                h.assertTrue(
                                        train.getBlocks().values().stream()
                                                        .filter(
                                                                b ->
                                                                        b.state()
                                                                                .is(
                                                                                        Trains.GAUGE
                                                                                                .get()))
                                                        .count()
                                                == 8,
                                        "FE indicators");
                                for (int r : new int[] {4, 9, 12, 17}) {
                                    for (int side : new int[] {-2, 2}) {
                                        var p =
                                                first.relative(back, r - 4)
                                                        .relative(back.getClockWise(), side)
                                                        .above(2);
                                        h.assertTrue(
                                                level.getBlockState(p).is(Trains.GAUGE.get()),
                                                "FE gauge row " + r + " side " + side);
                                    }
                                }
                                train.testCargo();
                            }
                            if (stock.freight()) {
                                long interfaces =
                                        train.getBlocks().values().stream()
                                                .filter(b -> b.state().is(Trains.CARGO_PORT.get()))
                                                .count();
                                h.assertTrue(interfaces == 12, "interfaces " + interfaces);
                                h.assertTrue(
                                        train.getBlocks().values().stream()
                                                        .filter(
                                                                b ->
                                                                        b.state()
                                                                                .is(
                                                                                        Trains.GAUGE
                                                                                                .get()))
                                                        .count()
                                                == (stock.goods() ? 0 : 8),
                                        "one display per side connector");
                                train.testCargo();
                                h.assertTrue(
                                        train.getBlocks().values().stream()
                                                        .filter(
                                                                b ->
                                                                        b.state()
                                                                                .is(
                                                                                        stock
                                                                                                        .goods()
                                                                                                ? Trains
                                                                                                        .HOLD
                                                                                                        .get()
                                                                                                : Trains
                                                                                                        .BIN
                                                                                                        .get()))
                                                        .count()
                                                == stock.bins(),
                                        "bin count");
                                for (int r : new int[] {3, 8, 13, 18}) {
                                    for (Direction side :
                                            new Direction[] {
                                                back.getClockWise(),
                                                back.getCounterClockWise(),
                                                Direction.UP
                                            }) {
                                        var p =
                                                row18.relative(back, r - 18)
                                                        .above(2)
                                                        .relative(side, 2);
                                        var psi = level.getBlockState(p);
                                        h.assertTrue(
                                                psi.is(Trains.CARGO_PORT.get())
                                                        && psi.getValue(DirectionalBlock.FACING)
                                                                == side
                                                        && Cargo.fixed(level, p, psi),
                                                "port " + p);
                                    }
                                }
                            }
                            for (var part : train.getBlocks().keySet()) {
                                h.assertTrue(
                                        part.getY() >= 0
                                                && part.getY() + 2
                                                        <= Layout.SPEC.maxHeightFromTrackBase(),
                                        "overheight " + stock);
                            }
                            h.assertTrue(
                                    train.getBlocks().values().stream()
                                                    .filter(b -> b.state().is(Trains.SERVICE.get()))
                                                    .count()
                                            == (stock == Stock.TRAM ? 2 : 0),
                                    "service door assembly");
                            long consoles =
                                    train.getBlocks().values().stream()
                                            .filter(b -> b.state().is(Trains.CONSOLE.get()))
                                            .count();
                            h.assertTrue(
                                    consoles == (stock.powered() && stock.lowRoofSeries() ? 1 : 0),
                                    "console " + stock);
                            if (stock.powered()) {
                                h.assertTrue(
                                        train.hasForwardControls()
                                                && train.getSeats().size()
                                                        == (stock.passenger() ? 9 : 1)
                                                && train.conductorSeats.containsKey(
                                                        row18.above(2)
                                                                .relative(
                                                                        back,
                                                                        stock.profile.driver() - 17)
                                                                .subtract(first)),
                                        "cab");
                            } else {
                                h.assertTrue(
                                        !train.hasForwardControls()
                                                && train.getSeats().size()
                                                        == (stock.passenger() ? 12 : 0),
                                        "interior " + stock);
                            }
                            h.assertTrue(
                                    train.getBlocks().values().stream()
                                                    .filter(b -> b.state().is(Trains.DOOR.get()))
                                                    .count()
                                            == stock.profile.doors().size() * 4,
                                    "doors " + stock);
                            System.out.println(
                                    "STOCK OK "
                                            + stock
                                            + " "
                                            + Layout.SPEC.paintOrder().get(paint)
                                            + " "
                                            + span
                                            + " "
                                            + back
                                            + " blocks="
                                            + train.getBlocks().size());
                            if (stock == Stock.COACH) {
                                h.assertTrue(
                                        level.isEmptyBlock(first.above(5)),
                                        "unexpected seventh layer");
                                var top = level.getBlockState(first.above(4));
                                level.setBlockAndUpdate(
                                        first.above(5),
                                        top.setValue(
                                                Engine.PART,
                                                top.getValue(Engine.PART) + Layout.AREA));
                                h.assertTrue(
                                        level.getBlockState(first.above(5))
                                                .getCollisionShape(level, first.above(5))
                                                .isEmpty(),
                                        "legacy roof collision");
                                level.setBlockAndUpdate(
                                        last.above(5), Blocks.STONE.defaultBlockState());
                            }
                            if (stock.freight() || stock.tanker()) {
                                train.checkRemoval(false);
                            }
                            var hitPart =
                                    paint % 3 == 0
                                            ? anchor
                                            : paint % 3 == 1 ? anchor.relative(back, 9) : roof;
                            var target = level.getBlockState(hitPart);
                            var expectedItem = stock.item.get();
                            level.getBlockState(hitPart)
                                    .getBlock()
                                    .playerWillDestroy(level, hitPart, target, player);
                            level.removeBlock(hitPart, false);
                            var drops =
                                    level.getEntitiesOfClass(
                                            ItemEntity.class,
                                            new AABB(hitPart).inflate(1),
                                            drop -> drop.getItem().is(expectedItem));
                            h.assertTrue(
                                    drops.size() == 1
                                            && drops.getFirst().getItem().getCount() == 1
                                            && CargoEngine.straight(drops.getFirst().getItem())
                                                    == straight
                                            && Livery.of(drops.getFirst().getItem()).equals(livery),
                                    "wrong drop count or colour " + expectedItem);
                            drops.forEach(Entity::discard);
                            if (stock == Stock.COACH) {
                                h.assertTrue(
                                        level.isEmptyBlock(first.above(5))
                                                && level.getBlockState(last.above(5))
                                                        .is(Blocks.STONE),
                                        "old crest removed without disturbing adjacent blocks");
                                level.removeBlock(last.above(5), false);
                            }
                            for (var p : train.getBlocks().keySet()) {
                                var world = p.offset(first);
                                if (!world.equals(first) && !world.equals(last)) {
                                    h.assertTrue(level.isEmptyBlock(world), "leftover " + p);
                                }
                            }
                            h.assertTrue(
                                    level.getBlockState(last) == bogey
                                            && level.getBlockState(first) == bogey,
                                    "bogeys");
                            if (paint == 0 && stock.powered() && stock.lowRoofSeries()) {
                                var slot =
                                        row18.relative(back, stock.profile.driver() - 17).above(2);
                                var body = stock.item.get().getDefaultInstance();
                                player.setItemInHand(InteractionHand.MAIN_HAND, body);
                                player.setShiftKeyDown(true);
                                h.assertTrue(
                                        body.useOn(
                                                                new UseOnContext(
                                                                        player,
                                                                        InteractionHand.MAIN_HAND,
                                                                        hit))
                                                        .consumesAction()
                                                && level.isEmptyBlock(slot),
                                        "free driver position");
                                player.setShiftKeyDown(false);
                                var burner =
                                        AllBlocks.BLAZE_BURNER
                                                .getDefaultState()
                                                .setValue(
                                                        BlazeBurnerBlock.HEAT_LEVEL,
                                                        BlazeBurnerBlock.HeatLevel.SMOULDERING);
                                level.setBlockAndUpdate(slot, burner);
                                var automatic = new CarriageContraption(back);
                                h.assertTrue(
                                        automatic.assemble(level, first)
                                                && automatic.blockConductors.getFirst()
                                                && automatic.getSeats().size()
                                                        == (stock.passenger() ? 8 : 0),
                                        "burner conductor " + stock + " " + back);
                                level.getBlockState(roof)
                                        .getBlock()
                                        .playerWillDestroy(
                                                level, roof, level.getBlockState(roof), player);
                                level.removeBlock(roof, false);
                                h.assertTrue(
                                        AllBlocks.BLAZE_BURNER.has(level.getBlockState(slot)),
                                        "preserve user burner");
                                level.removeBlock(slot, false);
                                level.getEntitiesOfClass(
                                                ItemEntity.class,
                                                new AABB(roof).inflate(1),
                                                drop -> drop.getItem().is(expectedItem))
                                        .forEach(Entity::discard);
                            }
                            level.removeBlock(first, false);
                            level.removeBlock(last, false);
                        }
                    }
                }
            }
        }
        h.succeed();
    }

    private static boolean isDamaged(ItemStack stack) {
        return stack.getDamageValue() > 0;
    }
}
