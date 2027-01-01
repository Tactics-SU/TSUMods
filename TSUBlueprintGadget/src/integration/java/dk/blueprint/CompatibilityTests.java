package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.permissions.Action;
import com.minecolonies.core.colony.Colony;
import com.ldtteam.structurize.blueprints.v1.BlueprintUtil;
import com.simibubi.create.content.trains.track.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.neoforged.fml.ModList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.*;

import java.util.*;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class CompatibilityTests {
    @GameTest(template = "empty", batch = "builderCopy", timeoutTicks = 300)
    public static void builderCopy(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var id = ResourceLocation.parse("minecolonies:medieval_oak/builder1");
        var template = level.getStructureManager().get(id).orElseThrow();
        var start = h.absolutePos(new BlockPos(0, 15, 0));
        var end = start.offset(template.getSize()).offset(-1, -1, -1);
        var settings = new StructurePlaceSettings().setIgnoreEntities(true).setKnownShape(true);
        h.assertTrue(template.placeInWorld(level, start, start, settings, level.random, 18), "builder placement");
        compareCopies(h, start, end, "blockhutbuilder");
    }

    @GameTest(template = "empty", batch = "stationCopy", timeoutTicks = 300)
    public static void stationCopy(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var file = ModList.get().getModFileById("minecolonies").getFile()
                .findResource("blueprints/minecolonies/jungle/infrastructure/rails/threewaystation2.blueprint");
        var tag = NbtIo.readCompressed(file, NbtAccounter.create(8_000_000));
        var plan = BlueprintUtil.readBlueprintFromNBT(tag, level.registryAccess());
        var start = h.absolutePos(new BlockPos(0, 15, 0));
        var end = start.offset(plan.getSizeX() - 1, plan.getSizeY() - 1, plan.getSizeZ() - 1);
        for (var pos : BlockPos.betweenClosed(start, end)) {
            var local = pos.subtract(start);
            level.setBlock(pos, plan.getBlockState(local), 18);
            var entity = level.getBlockEntity(pos);
            var data = plan.getTileEntityData(start, local);
            if (entity != null && data != null) {
                entity.loadWithComponents(data, level.registryAccess());
            }
        }
        compareCopies(h, start, end, "decorationcontroller");
    }

    private static void compareCopies(GameTestHelper h, BlockPos start, BlockPos end, String name) throws Exception {
        var level = h.getLevel();
        var hut = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("minecolonies", name));
        BlockPos anchor = null;
        for (var pos : BlockPos.betweenClosed(start, end)) {
            var state = level.getBlockState(pos);
            if (state.is(hut)) {
                anchor = pos.immutable();
            }
            var block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            if (block.equals("structurize:blocksubstitution")) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
            } else if (block.equals("structurize:blocksolidsubstitution")) {
                level.setBlock(pos, Blocks.DIRT.defaultBlockState(), 18);
            }
        }
        h.assertTrue(anchor != null && level.getBlockEntity(anchor) != null, "missing " + name);
        var player = BlueprintTests.survival(h, "BuilderCopy");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        var hand = InteractionHand.MAIN_HAND;
        player.setItemInHand(hand, tool);
        GadgetMode.handle(player, GadgetMode.COPYING.request(null, false));
        GadgetNBT.setCopyStartPos(tool, start);
        GadgetNBT.setCopyEndPos(tool, end);
        var hit = new BlockHitResult(end.getCenter(), Direction.UP, end, false);
        var context = new ItemActionContext(end, hit, player, level, hand, tool);
        var world = BG2Data.get(player.server.overworld());
        long originalCount = 0;
        for (boolean withHut : List.of(true, false)) {
            if (!withHut) {
                level.setBlock(anchor, Blocks.AIR.defaultBlockState(), 18);
            }
            ((Blueprint.Gadget) tool.getItem()).buildAndStore(context, tool);
            var cells = world.getCopyPasteList(GadgetNBT.getUUID(GadgetCopy.buffer(tool)), false);
            long count = cells.stream().filter(c -> !c.state.isAir()).count();
            long huts = cells.stream().filter(c -> c.state.is(hut)).count();
            System.out.println(name + " withHut=" + withHut + " blocks=" + count + " huts=" + huts);
            h.assertTrue(huts == (withHut ? 1 : 0), "controller count " + huts);
            if (withHut) {
                originalCount = count;
                h.assertTrue(count > 1, "empty building");
            } else {
                h.assertTrue(count == originalCount - 1, "other blocks changed");
            }
            if (name.equals("decorationcontroller")) {
                h.assertTrue(cells.stream().anyMatch(c -> c.state.is(Blocks.RAIL)), "station rails missing");
            }
            var data = BG2Data.statePosListToNBTMapArray(cells);
            var code = new ShareCode(name, data).exportCode(level);
            var restored = code.startsWith(FolderCode.PREFIX)
                    ? FolderCode.decode(code, level, new CompoundTag()).preview(1)
                    : ShareCode.decode(code, level).data();
            h.assertTrue(data.equals(restored), "builder changed in transit");
            System.out.println(name + " exchange PASSED chars=" + code.length());
        }
        h.succeed();
    }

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
