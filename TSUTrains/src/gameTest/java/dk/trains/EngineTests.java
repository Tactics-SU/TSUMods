package dk.trains;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("tsutrains")
@PrefixGameTestTemplate(false)
public class EngineTests {
    @GameTest(template = "empty")
    public static void stationDoors(GameTestHelper h) {
        for (int row = -1; row <= 20; row++)
        for (int col = -1; col <= 5; col++)
        for (int y = -1; y <= 7; y++) {
            boolean expected = row >= 2 && row <= 17 && (col == 0 || col == 4) && (y == 2 || y == 3);
            h.assertTrue(Layout.allowsDoor(row, col, y) == expected, "door zone " + row + "/" + col + "/" + y);
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void tankerLimits(GameTestHelper h) {
        h.assertTrue(Layout.SPEC.maxHeightFromTrackBase() == 7 && Layout.SPEC.bodyOffset() == 1, "height datum");
        int allowed = 0;
        for (var face : Layout.Face.values())
        for (int row = -1; row <= 20; row++)
        for (int col = -1; col <= 5; col++)
        for (int layer = -1; layer <= 7; layer++) {
            boolean side = (face == Layout.Face.SIDE_LOW_COLUMN && col == 0)
                    || (face == Layout.Face.SIDE_HIGH_COLUMN && col == 4);
            boolean expected = row >= 2 && row <= 17 && ((side && layer >= 2 && layer <= 4)
                    || (face == Layout.Face.ROOF && col == 2 && layer == 5));
            boolean actual = Layout.allowsConnector(Stock.TANKER, face, row, col, layer);
            h.assertTrue(actual == expected, "zone " + face + " " + row + "/" + col + "/" + layer);
            h.assertTrue(!Layout.allowsConnector(Stock.BOXCAR, face, row, col, layer), "unexpected cargo zone");
            if (actual) allowed++;
        }
        h.assertTrue(allowed == 112, "tank envelope");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void locomotive(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        for (var stock : Stock.values()) for (int paint=0; paint<stock.paints.size(); paint++)
        for (int span : new int[]{13, 14, 15})
        for (Direction back : Direction.Plane.HORIZONTAL) {
            var first = h.absolutePos(new BlockPos(12, 2, 12)).relative(back, -7);
            var last = first.relative(back, span);
            var row18 = first.relative(back, span == 15 ? 15 : 14);
            var bogey = AllBlocks.SMALL_BOGEY.getDefaultState().setValue(AbstractBogeyBlock.AXIS, back.getAxis());
            level.setBlockAndUpdate(first, bogey);
            level.setBlockAndUpdate(last, bogey);
            var stack = stock.paints.get(paint).get().getDefaultInstance();
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var hit = new BlockHitResult(Vec3.atCenterOf(first), Direction.UP, first, false);
            var ctx = new UseOnContext(player, InteractionHand.MAIN_HAND, hit);
            var roof = last.relative(back.getClockWise()).above(stock.passenger() || stock.powered() ? stock.top : 0);
            level.setBlockAndUpdate(roof, Blocks.STONE.defaultBlockState());
            h.assertTrue(stack.useOn(ctx) == InteractionResult.FAIL && !stack.isEmpty()
                    && level.isEmptyBlock(first.above()), "roof obstruction");
            level.removeBlock(roof, false);
            h.assertTrue(stack.useOn(ctx).consumesAction() && stack.isEmpty(), "locomotive placement");
            if (stock.powered() && stock.lowRoofSeries()) {
                var chair = row18.relative(back, stock.profile.driver()-17).above(2);
                var state = level.getBlockState(chair);
                h.assertTrue(state.is(Trains.DRIVER.get()) && state.getValue(CabConsole.FACING)==back
                    && Engine.mounted(level.getBlockState(chair.below()),state), "driver chair");
            }
            var anchor = row18.relative(back, -17).relative(back.getClockWise(), Layout.SPEC.renderColumn()-Layout.CENTER);
            for (int row=0; row<Layout.LENGTH; row++) {
                var cell = level.getBlockState(anchor.relative(back, row));
                h.assertTrue(cell.is(stock.block.get()) && cell.getValue(Engine.PART) == Engine.section(row, paint)
                        && Engine.cell(cell) == Engine.section(row, 0), "paint anchor " + row);
            }
            if (stock.passenger()) {
                var crown = row18.relative(back, -7).above(stock.top);
                var state = level.getBlockState(crown);
                h.assertTrue(state.is(stock.block.get()) && state.getCollisionShape(level, crown).max(Direction.Axis.Y)
                        == (stock.lowRoofSeries() ? 13 / 16d : 1), "passenger crown height");
            }
            if (stock.passenger() && stock.lowRoofSeries()) {
                var chair = row18.relative(back, stock.profile.seatRows().getFirst()-17).above().relative(back.getClockWise());
                h.assertTrue(AllBlocks.SEATS.get(net.minecraft.world.item.DyeColor.RED).has(level.getBlockState(chair)),
                        "express coach upholstery");
            }
            for (var pivot : new BlockPos[]{first, last}) {
                h.assertTrue(level.getBlockState(pivot) == bogey, "bogey replaced");
                for (int side : new int[]{-1, 1})
                    h.assertTrue(level.getBlockState(pivot.relative(back.getClockWise(), side)).is(stock.block.get()), "floor beside bogey");
            }
            for (int row : stock.profile.doors()) for (int side : new int[]{-2, 2}) {
                var door = row18.relative(back, row - 17).above().relative(back.getClockWise(), side);
                h.assertTrue(level.getBlockState(door.below()).is(stock.block.get())
                        && level.getBlockState(door).is(Trains.DOOR.get())
                        && level.getBlockState(door.above()).is(Trains.DOOR.get()), "station threshold");
                var panel = level.getBlockState(door);
                h.assertTrue(panel.getValue(IntegratedDoor.PAINT).getName().equals(Layout.SPEC.paintOrder().get(paint))
                        && panel.getValue(IntegratedDoor.SERIES) == stock.lowRoofSeries()
                        && level.getBlockState(door.above()).getValue(IntegratedDoor.SERIES) == stock.lowRoofSeries(),
                        "door trim " + stock);
                if (stock.lowRoofSeries()) {
                    var facing = panel.getValue(DoorBlock.FACING);
                    var shape = panel.getCollisionShape(level, door);
                    var axis = facing.getAxis();
                    double inset = facing.getAxisDirection() == Direction.AxisDirection.POSITIVE
                            ? shape.min(axis) : 1 - shape.max(axis);
                    h.assertTrue(inset == 2/16d, "door offset " + stock);
                }
                var click = new BlockHitResult(Vec3.atCenterOf(door), Direction.UP, door, false);
                for (boolean open : new boolean[]{true, false}) {
                    level.getBlockState(door).useWithoutItem(level, player, click);
                    h.assertTrue(level.getBlockState(door.above()).getValue(DoorBlock.OPEN) == open, "door");
                    if (stock.passenger()) {
                        var partner = door.relative(back, stock.door(row+1, 0) ? 1 : -1);
                        h.assertTrue(level.getBlockState(partner).getValue(DoorBlock.HINGE)
                                != level.getBlockState(door).getValue(DoorBlock.HINGE), "opposite hinges");
                        h.assertTrue(level.getBlockState(partner).getValue(DoorBlock.OPEN) == open
                                && level.getBlockState(partner.above()).getValue(DoorBlock.OPEN) == open, "paired opening");
                    }
                }
            }
            if (stock == Stock.TRAM) {
                for (int col=-1;col<=1;col++) for (int y=1;y<=2;y++)
                    h.assertTrue(level.isEmptyBlock(row18.relative(back,-14).relative(back.getClockWise(),col).above(y)),
                            "tram cross aisle");
                for (int r=0;r<stock.profile.partition();r++)
                    for(int side:new int[]{-2,2}) for(int dy=1;dy<=2;dy++)
                        h.assertTrue(level.getBlockState(row18.relative(back,r-17).relative(back.getClockWise(),side)
                                .above(dy)).is(stock.block.get()), "closed cab sides");
                var leaf = row18.relative(back, stock.profile.partition()-17).above();
                for (int side : new int[]{-1,1}) {
                    var jamb = leaf.relative(back.getClockWise(),side);
                    for (int dy=0;dy<3;dy++) h.assertTrue(level.getBlockState(jamb.above(dy)).is(stock.block.get()),"partition");
                }
                for(boolean open:new boolean[]{true,false}){
                    var doorState=level.getBlockState(leaf);
                    h.assertTrue(doorState.is(Trains.SERVICE.get()), "service door");
                    doorState.useWithoutItem(level,player,new BlockHitResult(Vec3.atCenterOf(leaf),Direction.UP,leaf,false));
                    h.assertTrue(level.getBlockState(leaf.above()).getValue(DoorBlock.OPEN)==open,"manual opening");
                }
                for (int row=5;row<=18;row++) for (int y=1;y<=2;y++)
                    h.assertTrue(level.isEmptyBlock(row18.relative(back,row-17).above(y)), "tram aisle");
            }
            var train = new CarriageContraption(back);
            h.assertTrue(train.assemble(level, first) && train.getSecondBogeyPos() != null, "assembly");
            for (var part : train.getBlocks().keySet())
                h.assertTrue(part.getY() >= 0 && part.getY() + 2 <= Layout.SPEC.maxHeightFromTrackBase(), "overheight " + stock);
            h.assertTrue(train.getBlocks().values().stream().filter(b -> b.state().is(Trains.SERVICE.get())).count()
                    == (stock == Stock.TRAM ? 2 : 0), "service door assembly");
            long consoles = train.getBlocks().values().stream().filter(b -> b.state().is(Trains.CONSOLE.get())).count();
            h.assertTrue(consoles == (stock.powered() && stock.lowRoofSeries() ? 1 : 0), "console " + stock);
            if (stock.powered()) h.assertTrue(train.hasForwardControls() && train.getSeats().size() == (stock.passenger() ? 17 : 1)
                    && train.conductorSeats.containsKey(row18.above(2).relative(back,stock.profile.driver() - 17).subtract(first)), "cab");
            else h.assertTrue(!train.hasForwardControls() && train.getSeats().size() == (stock.passenger() ? 20 : 0), "interior " + stock);
            h.assertTrue(train.getBlocks().values().stream().filter(b -> b.state().is(Trains.DOOR.get())).count() == stock.profile.doors().size()*4, "doors " + stock);
            System.out.println("STOCK OK " + stock + " " + Layout.SPEC.paintOrder().get(paint) + " " + span + " " + back + " blocks=" + train.getBlocks().size());
            if (stock == Stock.COACH) {
                h.assertTrue(level.isEmptyBlock(first.above(5)), "unexpected seventh layer");
                var top = level.getBlockState(first.above(4));
                level.setBlockAndUpdate(first.above(5), top.setValue(Engine.PART, top.getValue(Engine.PART) + Layout.AREA));
                h.assertTrue(level.getBlockState(first.above(5)).getCollisionShape(level, first.above(5)).isEmpty(),
                        "legacy roof collision");
                level.setBlockAndUpdate(last.above(5), Blocks.STONE.defaultBlockState());
            }
            var hitPart = span == 13 ? anchor : span == 14 ? anchor.relative(back, 9) : roof;
            var target = level.getBlockState(hitPart);
            var expectedItem = stock.paints.get(paint).get();
            level.getBlockState(hitPart).getBlock().playerWillDestroy(level, hitPart, target, player);
            level.removeBlock(hitPart, false);
            var drops = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new AABB(hitPart).inflate(1), drop -> drop.getItem().is(expectedItem));
            h.assertTrue(!drops.isEmpty(), "wrong colour returned " + expectedItem);
            drops.forEach(net.minecraft.world.entity.Entity::discard);
            if (stock == Stock.COACH) {
                h.assertTrue(level.isEmptyBlock(first.above(5)) && level.getBlockState(last.above(5)).is(Blocks.STONE),
                        "old crest removed without disturbing adjacent blocks");
                level.removeBlock(last.above(5), false);
            }
            for (var p : train.getBlocks().keySet()) {
                var world = p.offset(first);
                if (!world.equals(first) && !world.equals(last)) h.assertTrue(level.isEmptyBlock(world), "leftover " + p);
            }
            h.assertTrue(level.getBlockState(last) == bogey && level.getBlockState(first) == bogey, "bogeys");
            if (paint == 0 && stock.powered() && stock.lowRoofSeries()) {
                var slot = row18.relative(back, stock.profile.driver()-17).above(2);
                var body = stock.item.get().getDefaultInstance();
                player.setItemInHand(InteractionHand.MAIN_HAND, body);
                player.setShiftKeyDown(true);
                h.assertTrue(body.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit)).consumesAction()
                        && level.isEmptyBlock(slot), "free driver position");
                player.setShiftKeyDown(false);
                var burner = AllBlocks.BLAZE_BURNER.getDefaultState().setValue(
                        com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HEAT_LEVEL,
                        com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel.SMOULDERING);
                level.setBlockAndUpdate(slot,burner);
                var automatic = new CarriageContraption(back);
                h.assertTrue(automatic.assemble(level,first) && automatic.blockConductors.getFirst()
                        && automatic.getSeats().size() == (stock.passenger() ? 16 : 0), "burner conductor " + stock + " " + back);
                level.getBlockState(roof).getBlock().playerWillDestroy(level,roof,level.getBlockState(roof),player);
                level.removeBlock(roof,false);
                h.assertTrue(AllBlocks.BLAZE_BURNER.has(level.getBlockState(slot)), "preserve user burner");
                level.removeBlock(slot,false);
                level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                        new AABB(roof).inflate(1), drop -> drop.getItem().is(expectedItem))
                        .forEach(net.minecraft.world.entity.Entity::discard);
            }
            level.removeBlock(first, false);
            level.removeBlock(last, false);
        }
        h.succeed();
    }
}
