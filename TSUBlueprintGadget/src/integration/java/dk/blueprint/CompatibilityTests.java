package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.core.colony.Colony;
import com.simibubi.create.content.trains.track.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.*;

import java.util.*;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class CompatibilityTests {
    private static void place(
            GameTestHelper h, ServerPlayer player, BlockPos target, BlockState state)
            throws Exception {
        var stack =
                new ItemStack(
                        BuiltInRegistries.ITEM.get(
                                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        var cat = Catalog.get(player.server, GadgetNBT.getUUID(stack));
        var row = cat.create("", "test", false);
        cat.store(
                row,
                BG2Data.statePosListToNBTMapArray(
                        new ArrayList<>(List.of(new StatePos(state, BlockPos.ZERO)))));
        cat.rows.put(row.getString("id"), row);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        h.assertTrue(
                new Library(player, stack, 2).apply(player, row, new CompoundTag(), "select"),
                "selection");
        stack.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(10000, false);
        player.getInventory().add(new ItemStack(state.getBlock(), 4));
        GadgetNBT.setAnchorPos(stack, target.below());
        stack.use(h.getLevel(), player, InteractionHand.MAIN_HAND);
    }

    @GameTest(template = "empty", batch = "rails")
    public static void rails(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "RailBuilder");
        var level = h.getLevel();
        var target = h.absolutePos(new BlockPos(1, 1, 1));
        p.setPos(target.getCenter().add(3, 0, 0));
        var track = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        var state = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO);
        level.setBlockAndUpdate(target.below(), Blocks.STONE.defaultBlockState());
        place(h, p, target, state);
        h.runAfterDelay(
                55,
                () -> {
                    h.assertTrue(
                            level.getBlockState(target).is(track),
                            "straight track missing: " + level.getBlockState(target));
                    h.assertTrue(
                            level.getBlockState(target).getValue(TrackBlock.SHAPE) == TrackShape.XO,
                            "wrong orientation");
                    h.succeed();
                });
    }

    @GameTest(template = "empty", batch = "curves")
    public static void endpoint(GameTestHelper h) throws Exception {
        var p = BlueprintTests.survival(h, "CurveBuilder");
        var target = h.absolutePos(new BlockPos(1, 1, 1));
        p.setPos(target.getCenter().add(3, 0, 0));
        var track = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        h.getLevel().setBlockAndUpdate(target.below(), Blocks.STONE.defaultBlockState());
        place(
                h,
                p,
                target,
                track.defaultBlockState()
                        .setValue(TrackBlock.SHAPE, TrackShape.XO)
                        .setValue(TrackBlock.HAS_BE, true));
        h.runAfterDelay(
                55,
                () -> {
                    h.assertTrue(
                            h.getLevel().getBlockState(target).is(track), "track endpoint missing");
                    var be = h.getLevel().getBlockEntity(target);
                    boolean connected =
                            be instanceof TrackBlockEntity te && !te.getConnections().isEmpty();
                    System.out.println(
                            "Blueprint curve endpoint connections present: " + connected);
                    h.assertTrue(
                            !connected, "unexpected connection without template block entity data");
                    h.succeed();
                });
    }

    @GameTest(template = "empty", batch = "zcolony")
    public static void protection(GameTestHelper h) throws Exception {
        var owner = BlueprintTests.survival(h, "Owner");
        var guest = BlueprintTests.survival(h, "Visitor");
        var level = h.getLevel();
        var target = h.absolutePos(new BlockPos(2, 1, 2)).offset(512, 0, 0);
        level.setChunkForced(target.getX() >> 4, target.getZ() >> 4, true);
        level.setBlockAndUpdate(target.below(), Blocks.STONE.defaultBlockState());
        owner.setPos(target.getCenter().add(1, 0, 0));
        guest.setPos(target.getCenter().add(2, 0, 0));
        var manager = IColonyManager.getInstance();
        var colony =
                (Colony)
                        manager.createColony(
                                level, target.below(), owner, "TestTown", "medievaloak");
        if (manager.getColonyByPosFromWorld(level, target) == null)
            colony.claimNewChunk(new ChunkPos(target));
        h.assertTrue(
                manager.getColonyByPosFromWorld(level, target) == colony, "unclaimed test chunk");
        h.assertTrue(
                !colony.getPermissions().hasPermission(guest, Action.PLACE_BLOCKS),
                "visitor can build");
        h.assertTrue(
                colony.getPermissions().hasPermission(owner, Action.PLACE_BLOCKS),
                "owner cannot build");
        h.runAfterDelay(
                15,
                () -> {
                    try {
                        place(h, guest, target, Blocks.STONE.defaultBlockState());
                        place(h, owner, target.above(), Blocks.STONE.defaultBlockState());
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
        h.runAfterDelay(
                55,
                () -> {
                    h.assertTrue(
                            level.getBlockState(target.above()).is(Blocks.STONE),
                            "owner build failed "
                                    + level.getBlockState(target.above())
                                    + " guest="
                                    + level.getBlockState(target)
                                    + " energy="
                                    + owner.getMainHandItem()
                                            .getCapability(Capabilities.EnergyStorage.ITEM)
                                            .getEnergyStored());
                    level.setChunkForced(target.getX() >> 4, target.getZ() >> 4, false);
                    h.assertTrue(
                            level.getBlockState(target).isAir(),
                            "visitor placed a block in protected area");
                    h.succeed();
                });
    }
}
