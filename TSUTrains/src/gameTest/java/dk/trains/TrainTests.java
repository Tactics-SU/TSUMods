package dk.trains;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;

import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("tsutrains")
@PrefixGameTestTemplate(false)
public class TrainTests {
    @GameTest(template = "empty")
    public static void carriage(GameTestHelper h) throws Exception {
        for (Direction back : Direction.Plane.HORIZONTAL) {
            for (boolean builtIn : new boolean[]{true, false})
                for (boolean burner : new boolean[]{true, false})
                    check(h, back, builtIn, burner);
        }
        h.succeed();
    }

    private static void check(GameTestHelper h, Direction back, boolean integrated, boolean burner) throws Exception {
        var level = h.getLevel();
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        var first = h.absolutePos(new BlockPos(12, 3, 12)).relative(back, -7);
        var last = first.relative(back, 14);
        var bogey = AllBlocks.SMALL_BOGEY.getDefaultState().setValue(AbstractBogeyBlock.AXIS, back.getAxis());
        level.setBlockAndUpdate(first, bogey);
        var stack = (integrated ? Trains.INTEGRATED : Trains.BODY).get().getDefaultInstance();
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var hit = new BlockHitResult(Vec3.atCenterOf(first), Direction.UP, first, false);
        var ctx = new UseOnContext(player, InteractionHand.MAIN_HAND, hit);
        h.assertTrue(stack.useOn(ctx) == InteractionResult.FAIL, "missing bogey");
        level.setBlockAndUpdate(last, bogey);
        var end = last.above().relative(back, 2).relative(back.getClockWise(), 2);
        level.setBlockAndUpdate(end, Blocks.STONE.defaultBlockState());
        h.assertTrue(stack.useOn(ctx) == InteractionResult.FAIL && stack.getCount() == 1
                && level.isEmptyBlock(first.above()), "blocked placement");
        level.removeBlock(end, false);
        if (integrated) {
            var top = first.above(3).relative(back, 13).relative(back.getClockWise(), 2);
            level.setBlockAndUpdate(top, Blocks.STONE.defaultBlockState());
            h.assertTrue(stack.useOn(ctx) == InteractionResult.FAIL && stack.getCount() == 1
                    && level.isEmptyBlock(first.above()), "door obstruction");
            level.removeBlock(top, false);
        }
        player.setShiftKeyDown(burner);
        var result = stack.useOn(ctx);
        player.setShiftKeyDown(false);
        h.assertTrue(result.consumesAction() && stack.isEmpty(), "placement " + result + " " + stack + " first " + level.getBlockState(first) + " last " + level.getBlockState(last) + " deck " + level.getBlockState(first.above()));

        var doors = new java.util.ArrayList<BlockPos>();
        for (int side : new int[]{-2, 2}) for (int offset : new int[]{2, 12}) {
            var lower = first.above(2).relative(back, offset).relative(back.getClockWise(), side);
            player.setYRot((side < 0 ? back.getClockWise() : back.getCounterClockWise()).toYRot());
            for (var p : java.util.List.of(lower, lower.relative(back))) {
                if (!integrated) {
                    h.assertTrue(level.isEmptyBlock(p), "slot already filled");
                    var item = AllBlocks.TRAIN_DOOR.asStack();
                    player.setItemInHand(InteractionHand.MAIN_HAND, item);
                    var click = new BlockHitResult(Vec3.atCenterOf(p.below()).add(0, .5, 0).relative(back, p.equals(lower) ? -.3 : .3), Direction.UP, p.below(), false);
                    h.assertTrue(item.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, click))
                            .consumesAction(), "manual door placement");
                }
                for (var half : java.util.List.of(p, p.above())) {
                    var attempt = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(
                            level, half, level.getBlockState(half), player);
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(attempt);
                    h.assertTrue(attempt.isCanceled() == integrated, "door dismantling");
                }
                doors.add(p);
                doors.add(p.above());
            }
            for (boolean open : new boolean[]{true, false}) {
                var click = new BlockHitResult(Vec3.atCenterOf(lower), Direction.UP, lower, false);
                level.getBlockState(lower).useWithoutItem(level, player, click);
                for (var p : java.util.List.of(lower, lower.relative(back), lower.above(), lower.relative(back).above()))
                    h.assertTrue(level.getBlockState(p).getValue(DoorBlock.OPEN) == open,
                            "pair " + integrated + " " + back + " " + level.getBlockState(p));
            }
        }
        player.setYRot(back.getOpposite().toYRot());
        var socket = first.above(2).relative(back, -1);
        var driver = first.above(3);
        var seats = new java.util.ArrayList<BlockPos>();
        if (!burner) seats.add(driver);
        else {
            h.assertTrue(level.isEmptyBlock(driver), "driver slot");
            var item = AllBlocks.BLAZE_BURNER.asStack();
            player.setItemInHand(InteractionHand.MAIN_HAND, item);
            var click = new BlockHitResult(Vec3.atCenterOf(driver.below()).add(0, .5, 0), Direction.UP, driver.below(), false);
            h.assertTrue(item.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, click))
                    .consumesAction(), "placing burner");
        }
        for (int side : new int[]{-1, 1}) {
            var line = first.above(2).relative(back.getClockWise(), side);
            for (int i = 5; i <= 10; i++) seats.add(line.relative(back, i));
            seats.add(line.above().relative(back, 14));
        }
        for (var p : seats) {
            var color = p.equals(driver) ? net.minecraft.world.item.DyeColor.BLACK : net.minecraft.world.item.DyeColor.CYAN;
            var seat = AllBlocks.SEATS.get(color);
            if (!integrated) {
                h.assertTrue(level.isEmptyBlock(p), "occupied seat slot");
                var item = seat.asStack();
                player.setItemInHand(InteractionHand.MAIN_HAND, item);
                var click = new BlockHitResult(Vec3.atCenterOf(p.below()).add(0, .5, 0), Direction.UP, p.below(), false);
                h.assertTrue(item.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, click))
                        .consumesAction(), "placing seat");
            }
            h.assertTrue(seat.has(level.getBlockState(p)), "seat type");
        }
        var extra = first.above().relative(back, 4);
        for (var floor : java.util.List.of(socket, extra)) {
            if (integrated && floor.equals(socket)) continue;
            var controls = AllBlocks.TRAIN_CONTROLS.asStack();
            player.setItemInHand(InteractionHand.MAIN_HAND, controls);
            var click = new BlockHitResult(Vec3.atCenterOf(floor).add(0, .5, 0), Direction.UP, floor, false);
            h.assertTrue(controls.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, click))
                    .consumesAction(), "placing controls");
        }
        for (var p : java.util.stream.Stream.concat(seats.stream(), java.util.stream.Stream.of(socket.above())).toList()) {
            var attempt = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(
                    level, p, level.getBlockState(p), player);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(attempt);
            h.assertTrue(attempt.isCanceled() == integrated, "seat or controls protection");
        }
        var train = new CarriageContraption(back);
        h.assertTrue(train.assemble(level, first), "assembly");
        h.assertTrue(train.getSecondBogeyPos() != null, "second bogey");
        h.assertTrue(train.hasForwardControls(), "controls " + back + level.getBlockState(socket.above()));
        h.assertTrue(train.getBlocks().size() == 138, "expected 138, got " + train.getBlocks().size());
        h.assertTrue(train.getBlocks().containsKey(socket.above().subtract(first)), "socket");
        if (burner) h.assertTrue(train.getSeats().size() == 14 && train.blockConductors.getFirst(), "burner");
        else h.assertTrue(train.getSeats().size() == 15 && train.conductorSeats.size() == 1
                && train.conductorSeats.containsKey(driver.subtract(first)), "driver seat");
        for (var p : seats) h.assertTrue(train.getSeats().contains(p.subtract(first)), "missing seat");
        for (var p : doors)
            h.assertTrue(train.getBlocks().containsKey(p.subtract(first)), "missing door");
        var broken = burner ? driver.below() : end;
        level.getBlockState(broken).getBlock().playerWillDestroy(level, broken, level.getBlockState(broken), player);
        level.removeBlock(broken, false);
        h.assertTrue(level.isEmptyBlock(driver), "driver left behind");
        h.assertTrue(level.isEmptyBlock(first.above()) && level.getBlockState(last) == bogey, "removal");
        for (var p : seats) h.assertTrue(level.isEmptyBlock(p), "seat left behind");
        h.assertTrue(level.isEmptyBlock(socket.above()), "controls left behind");
        for (var p : doors) h.assertTrue(level.isEmptyBlock(p), "door left behind");
        for (var p : java.util.List.of(socket.above(), extra.above(), first, last))
            level.removeBlock(p, false);
    }
}
