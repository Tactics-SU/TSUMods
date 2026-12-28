package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class RailCopyTests {
    private static final int OFFSET = 12;
    private static final int SUPPLY = 32;

    private static TrackBlock trackBlock() {
        return (TrackBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
    }

    private static boolean connected(ServerLevel level, BlockPos a, BlockPos b) {
        return level.getBlockEntity(a) instanceof TrackBlockEntity te
                && te.getConnections().containsKey(b);
    }

    private static boolean graphHasCurve(BlockPos from, BlockPos to) {
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var node : graph.getNodes()) {
                for (var edge : graph.getConnectionsFrom(graph.locateNode(node)).values()) {
                    if (edge.isTurn() && edge.getTurn().bePositions.getFirst().equals(from)
                            && edge.getTurn().bePositions.getSecond().equals(to)) return true;
                }
            }
        }
        return false;
    }

    private static void bend(ServerLevel level, TrackBlock track, BlockPos a, BlockPos b) {
        bend(level, track, a, b, new Vec3(1, 0, 0), new Vec3(0, 0, -1));
    }

    private static void bend(ServerLevel level, TrackBlock track, BlockPos a, BlockPos b,
            Vec3 from, Vec3 to) {
        var up = new Vec3(0, 1, 0);
        var curve =
                new BezierConnection(
                        Couple.create(a, b),
                        Couple.create(
                                track.getCurveStart(level, a, level.getBlockState(a), from),
                                track.getCurveStart(level, b, level.getBlockState(b), to)),
                        Couple.create(from, to),
                        Couple.create(up, up),
                        true,
                        false,
                        TrackMaterial.ANDESITE);
        ((TrackBlockEntity) level.getBlockEntity(a)).addConnection(curve);
        ((TrackBlockEntity) level.getBlockEntity(b)).addConnection(curve.secondary());
    }

    private static Runnable keepTicking(ServerLevel level, BlockPos a, BlockPos c) {
        var forced = new java.util.HashSet<net.minecraft.world.level.ChunkPos>();
        for (var corner : java.util.List.of(a, a.east(5), c, c.east(5))) {
            var chunk = new net.minecraft.world.level.ChunkPos(corner);
            if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
        }
        return () -> forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
    }

    @GameTest(template = "empty", batch = "doubleturn", timeoutTicks = 150)
    public static void copyBothTurns(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "DoubleTurn");
        var track = trackBlock();
        var a = h.absolutePos(new BlockPos(1, 3, 1));
        var joint = a.offset(5, 0, 5);
        var c = a.south(10);
        var release = keepTicking(level, a.south(OFFSET), c.south(OFFSET));
        var rails = Map.of(a, TrackShape.XO, joint, TrackShape.ZO, c, TrackShape.XO);
        rails.forEach((pos, shape) -> {
            level.setBlockAndUpdate(pos, track.defaultBlockState()
                    .setValue(TrackBlock.SHAPE, shape).setValue(TrackBlock.HAS_BE, true));
            level.setBlockAndUpdate(pos.south(OFFSET).below(), Blocks.STONE.defaultBlockState());
        });
        bend(level, track, a, joint);
        bend(level, track, joint, c, new Vec3(0, 0, 1), new Vec3(1, 0, 0));
        copyAndPaste(h, player, track, a, c.east(5), rails);
        h.runAfterDelay(100, () -> {
            h.assertTrue(graphHasCurve(a.south(OFFSET), joint.south(OFFSET))
                    && graphHasCurve(joint.south(OFFSET), c.south(OFFSET)), "missing double turn");
            h.assertTrue(SUPPLY - player.getInventory().countItem(track.asItem()) == 17, "double turn cost");
            release.run();
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "sharedturn", timeoutTicks = 230)
    public static void consecutiveTurns(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "SharedTurn");
        var track = trackBlock();
        var start = h.absolutePos(new BlockPos(1, 3, 1));
        var end = start.offset(5, 0, 5);
        var rails = Map.of(start, TrackShape.XO, end, TrackShape.ZO);
        rails.forEach((pos, shape) -> level.setBlockAndUpdate(pos, track.defaultBlockState()
                .setValue(TrackBlock.SHAPE, shape).setValue(TrackBlock.HAS_BE, true)));
        bend(level, track, start, end);
        var a = start.south(OFFSET);
        var joint = end.south(OFFSET);
        var c = a.south(10);
        var release = keepTicking(level, a, c);
        for (var pos : java.util.List.of(a, joint, c))
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        copyAndPaste(h, player, track, start, end, rails);
        h.runAfterDelay(85, () -> {
            h.assertTrue(connected(level, a, joint), "first turn missing");
            var gadget = player.getMainHandItem();
            var data = BG2Data.get(player.server.overworld());
            var id = GadgetNBT.getUUID(gadget);
            data.addToCopyPaste(id, StatePos.rotate90Degrees(data.getCopyPasteList(id, false), null));
            GadgetNBT.setCopyUUID(gadget);
            GadgetNBT.setAnchorPos(gadget, joint.below());
            var hit = new BlockHitResult(joint.getCenter(), Direction.UP, joint, false);
            var click = net.neoforged.neoforge.common.CommonHooks.onRightClickBlock(
                    player, InteractionHand.MAIN_HAND, joint, hit);
            h.assertTrue(!click.isCanceled() && click.getUseBlock().isFalse()
                    && !click.getUseItem().isFalse(), "track consumed blueprint click");
            gadget.use(level, player, InteractionHand.MAIN_HAND);
        });
        h.runAfterDelay(180, () -> {
            h.assertTrue(connected(level, a, joint) && connected(level, joint, a), "first turn lost");
            h.assertTrue(connected(level, joint, c) && connected(level, c, joint), "second turn missing");
            h.assertTrue(graphHasCurve(a, joint) && graphHasCurve(joint, c), "disconnected graph");
            h.assertTrue(SUPPLY - player.getInventory().countItem(track.asItem()) == 3 + 2 * 7,
                    "shared endpoint charged twice or curve unpaid");
            release.run();
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "railcopy", timeoutTicks = 320)
    public static void copyTrack(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "RailCopy");
        var track = trackBlock();
        var start = h.absolutePos(new BlockPos(1, 3, 1));
        var target = start.south(OFFSET);
        // All three paste locations must tick, including the distant shortage test.
        var forced = new java.util.HashSet<net.minecraft.world.level.ChunkPos>();
        for (int x = 0; x <= 29; x++)
            for (int z : java.util.List.of(0, 7)) {
                var chunk = new net.minecraft.world.level.ChunkPos(target.offset(x, 0, z));
                if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
            }
        var a = start.east(2);
        var b = a.offset(5, 0, 5);
        var end = b.south(2);
        Map<BlockPos, TrackShape> rails = new LinkedHashMap<>();
        for (int i = 0; i < 3; i++) {
            rails.put(start.east(i), TrackShape.XO);
            rails.put(b.south(i), TrackShape.ZO);
        }
        rails.forEach((pos, shape) -> {
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos.south(OFFSET).below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos, track.defaultBlockState()
                    .setValue(TrackBlock.SHAPE, shape)
                    .setValue(TrackBlock.HAS_BE, pos.equals(a) || pos.equals(b)));
        });
        bend(level, track, a, b);
        h.assertTrue(connected(level, a, b) && connected(level, b, a), "invalid source curve");

        copyAndPaste(h, player, track, start, end, rails);
        h.runAfterDelay(100, () -> {
            h.assertTrue(connected(level, a, b) && connected(level, b, a), "source curve lost");
            verifyTracks(h, rails);
            var fake = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:fake_track"));
            // Only Create should generate the collision blocks under the rebuilt curve.
            long leftovers = BlockPos.betweenClosedStream(target, end.south(OFFSET))
                    .filter(pos -> level.getBlockState(pos).is(fake)).count();
            System.out.println("Rail paste: remaining fake tracks=" + leftovers);
            boolean forward = connected(level, a.south(OFFSET), b.south(OFFSET));
            boolean reverse = connected(level, b.south(OFFSET), a.south(OFFSET));
            int spent = SUPPLY - player.getInventory().countItem(track.asItem());
            System.out.println("Rail paste: 6 orientations OK, spent=" + spent
                    + ", forward=" + forward + ", reverse=" + reverse);
            h.assertTrue(forward && reverse, "missing curve");
            var source = ((TrackBlockEntity) level.getBlockEntity(a)).getConnections().get(b);
            var pasted = ((TrackBlockEntity) level.getBlockEntity(a.south(OFFSET)))
                    .getConnections().get(b.south(OFFSET));
            h.assertTrue(Math.abs(source.getLength() - pasted.getLength()) < .001, "curve length");
            int cost = rails.size() + source.getTrackItemCost();
            h.assertTrue(spent == cost, "wrong rail cost");
            h.assertTrue(graphHasCurve(a.south(OFFSET), b.south(OFFSET)), "missing graph edge");
            var gadget = player.getMainHandItem();
            var data = BG2Data.get(player.server.overworld());
            var id = GadgetNBT.getUUID(gadget);
            var rotated = StatePos.rotate90Degrees(data.getCopyPasteList(id, false), null);
            h.assertTrue(rotated instanceof RailPlan, "rotation lost rail data");
            data.addToCopyPaste(id, rotated);
            GadgetNBT.setCopyUUID(gadget);
            var base = target.east(17);
            for (var cell : rotated) if (cell.state.is(track))
                level.setBlockAndUpdate(base.offset(cell.pos).below(), Blocks.STONE.defaultBlockState());
            GadgetNBT.setAnchorPos(gadget, base.below());
            gadget.use(level, player, InteractionHand.MAIN_HAND);
        });
        h.runAfterDelay(185, () -> {
            var base = target.east(17);
            var from = base.south(2);
            var to = base.offset(-5, 0, 7);
            h.assertTrue(connected(level, from, to) && connected(level, to, from), "rotated turn");
            h.assertTrue(graphHasCurve(from, to), "missing rotated graph edge");
            h.assertTrue(level.getBlockState(from).getValue(TrackBlock.SHAPE) == TrackShape.ZO,
                    "rotated track orientation");
            System.out.println("Rail graph: original paste and 90 degree rotation OK");
            // After two 13-rail builds only the six solid cells are affordable.
            var last = target.east(29);
            var gadget = player.getMainHandItem();
            var data = BG2Data.get(player.server.overworld());
            for (var cell : data.getCopyPasteList(GadgetNBT.getUUID(gadget), false))
                if (cell.state.is(track))
                    level.setBlockAndUpdate(last.offset(cell.pos).below(), Blocks.STONE.defaultBlockState());
            GadgetNBT.setAnchorPos(gadget, last.below());
            gadget.use(level, player, InteractionHand.MAIN_HAND);
        });
        h.runAfterDelay(280, () -> {
            var last = target.east(29);
            var from = last.south(2);
            var to = last.offset(-5, 0, 7);
            h.assertTrue(level.getBlockState(from).is(track) && level.getBlockState(to).is(track),
                    "affordable track endpoints missing");
            h.assertTrue(!connected(level, from, to) && !connected(level, to, from)
                    && !graphHasCurve(from, to), "free connection on insufficient stock");
            h.assertTrue(player.getInventory().countItem(track.asItem()) == 0, "wrong shortage cost");
            for (var chunk : forced) level.setChunkForced(chunk.x, chunk.z, false);
            System.out.println("Rail shortage: no free or one-sided curve");
            h.succeed();
        });
    }

    private static void copyAndPaste(
            GameTestHelper h, ServerPlayer player, TrackBlock track,
            BlockPos start, BlockPos end, Map<BlockPos, TrackShape> rails) throws Exception {
        copyAndPaste(h, player, track, start, end, rails, OFFSET);
    }

    static void copyAndPaste(GameTestHelper h, ServerPlayer player, TrackBlock track,
            BlockPos start, BlockPos end, Map<BlockPos, TrackShape> rails, int offset)
            throws Exception {
        var level = h.getLevel();
        var target = start.south(offset);
        rails.forEach((pos, shape) ->
                h.assertTrue(level.getBlockState(pos).getValue(TrackBlock.SHAPE) == shape,
                        "unexpected source shape at " + pos));
        var hand = InteractionHand.MAIN_HAND;
        var copy = new ItemStack(Registration.CopyPaste_Gadget.get());
        player.setPos(start.getCenter().add(0, 0, -2));
        player.setItemInHand(hand, copy);
        GadgetNBT.setCopyStartPos(copy, start);
        GadgetNBT.setCopyEndPos(copy, end);
        var hit = new BlockHitResult(end.getCenter(), Direction.UP, end, false);
        Registration.CopyPaste_Gadget.get().buildAndStore(
                new ItemActionContext(end, hit, player, level, hand, copy), copy);
        var data = BG2Data.get(player.server.overworld());
        var captured = data.getCopyPasteList(GadgetNBT.getUUID(copy), false);
        var fake = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:fake_track"));
        long placeholders = captured.stream().filter(s -> s.state.is(fake)).count();
        System.out.println("Rail copy: tracks=" + rails.size() + ", fake=" + placeholders);
        if (offset != OFFSET) {
            h.assertTrue(captured instanceof RailPlan, "no network curves");
            System.out.println("Network captured=" + ((RailPlan) captured).arcs.size());
        }
        if (offset == OFFSET && rails.size() == 6) {
            h.assertTrue(captured instanceof RailPlan, "no captured rail plan");
            h.assertTrue(placeholders == 0, "fake tracks copied");
            var tag = BG2Data.statePosListToNBTMapArray(captured);
            for (var mirror : java.util.List.of(BlueprintTransform.X, BlueprintTransform.Z)) {
                var reflected = BG2Data.statePosListFromNBTMapArray(mirror.apply(tag));
                h.assertTrue(reflected instanceof RailPlan, "mirror lost track plan");
                var original = ((RailPlan) captured).arcs.getFirst();
                var flipped = ((RailPlan) reflected).arcs.getFirst();
                h.assertTrue(flipped.a().pos().equals(mirror.pos(original.a().pos()))
                        && flipped.b().pos().equals(mirror.pos(original.b().pos())), "wrong mirrored endpoints");
                var before = CreateTracks.curve(original, BlockPos.ZERO);
                var after = CreateTracks.curve(flipped, BlockPos.ZERO);
                for (int i = 0; i <= 16; i++) {
                    var point = before.getPosition(i / 16d);
                    var expected = mirror == BlueprintTransform.X ? new Vec3(1 - point.x, point.y, point.z)
                            : new Vec3(point.x, point.y, 1 - point.z);
                    h.assertTrue(after.getPosition(i / 16d).distanceTo(expected) < .001, "wrong mirrored curve");
                }
            }
            var preview = new PreviewSelection(message -> {});
            var response = new CompoundTag();
            response.put("data", tag);
            preview.load(response, player, false);
            var material = preview.materials().getFirst();
            h.assertTrue(preview.need(material) == 13 && preview.rails().visible.size() == 1,
                    "curve estimate or preview");
            var endpoint = preview.visible().stream()
                    .filter(cell -> cell.state.getValue(TrackBlock.HAS_BE)).findFirst().orElseThrow();
            preview.omit(endpoint);
            h.assertTrue(preview.need(material) == 5 && preview.rails().visible.isEmpty(),
                    "removing one end should remove the curve and its cost");
            var filter = new CompoundTag();
            preview.writeFilter(filter);
            var filtered = MaterialFilter.apply(player, tag, java.util.Set.of(), filter.getIntArray("removed"));
            h.assertTrue(!(BG2Data.statePosListFromNBTMapArray(filtered) instanceof RailPlan),
                    "filter retained dangling rail");
            preview.undo();
            h.assertTrue(preview.need(material) == 13 && preview.rails().visible.size() == 1,
                    "restoring endpoint should restore curve and cost");
            preview.setPivot(endpoint);
            var change = new CompoundTag();
            preview.writeFilter(change);
            var shifted = FilterRequest.read(change).apply(player, tag);
            var model = BG2Data.statePosListFromNBTMapArray(shifted);
            h.assertTrue(model instanceof RailPlan, "shift lost track plan");
            var arc = ((RailPlan) model).arcs.getFirst();
            h.assertTrue(arc.a().pos().equals(BlockPos.ZERO) || arc.b().pos().equals(BlockPos.ZERO),
                    "shift lost track endpoint");
            var code = new ShareCode("Rail", shifted).encode(level);
            var decoded = ShareCode.decode(code, level).data();
            h.assertTrue(BG2Data.statePosListFromNBTMapArray(decoded) instanceof RailPlan,
                    "code lost curve");
        }
        h.assertTrue(captured.stream().filter(s -> s.state.is(track)).count() == rails.size(),
                "BG2 did not capture all tracks");

        if (offset != OFFSET && rails.size() == 6) {
            // Exercise the ascending curve through the unmodified BG2 item, without importing.
            GadgetNBT.setMode(copy, new com.direwolf20.buildinggadgets2.util.modes.Paste());
            copy.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
            player.getInventory().add(new ItemStack(track, SUPPLY));
            player.setPos(target.getCenter().add(0, 0, -2));
            GadgetNBT.setAnchorPos(copy, target.below());
            copy.use(level, player, hand);
            System.out.println("Basic Copy-Paste Gadget: incline");
            return;
        }

        var gadget = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        player.setItemInHand(hand, gadget);
        player.getInventory().setItem(12, copy);
        var library = new Library(player, gadget, 2);
        library.inventoryTemplates(player);
        var request = new CompoundTag();
        request.putString("id", "12");
        request.putString("name", "Rail curve");
        h.assertTrue(library.apply(player, request, new CompoundTag(), "loadAs"), "rail import");
        gadget.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        player.getInventory().add(new ItemStack(track, SUPPLY));
        player.setPos(target.getCenter().add(0, 0, -2));
        GadgetNBT.setAnchorPos(gadget, target.below());
        gadget.use(level, player, hand);
    }

    private static void verifyTracks(GameTestHelper h, Map<BlockPos, TrackShape> rails) {
        rails.forEach((pos, shape) -> {
            var state = h.getLevel().getBlockState(pos.south(OFFSET));
            h.assertTrue(state.getBlock() instanceof TrackBlock
                            && state.getValue(TrackBlock.SHAPE) == shape,
                    "expected " + shape + " at " + pos.south(OFFSET) + ", got " + state);
        });
    }

    @GameTest(template = "empty", batch = "railshapes", timeoutTicks = 200)
    public static void trackShapes(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "RailShapes");
        var track = trackBlock();
        var start = h.absolutePos(new BlockPos(1, 3, 1));
        var end = start.offset(4, 1, 4);
        Map<BlockPos, TrackShape> rails = new LinkedHashMap<>();
        rails.put(start, TrackShape.PD);
        rails.put(start.offset(1, 0, 1), TrackShape.PD);
        rails.put(start.east(4), TrackShape.ND);
        rails.put(start.offset(3, 0, 1), TrackShape.ND);
        rails.put(start.south(4), TrackShape.CR_O);
        rails.put(start.offset(2, 0, 4), TrackShape.AE);
        rails.put(start.offset(3, 1, 4), TrackShape.XO);
        rails.put(end, TrackShape.XO);
        rails.forEach((pos, shape) -> {
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos.south(OFFSET).below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos, track.defaultBlockState().setValue(TrackBlock.SHAPE, shape));
        });
        player.getInventory().add(new ItemStack(Blocks.STONE, 8));
        copyAndPaste(h, player, track, start, end, rails);
        h.runAfterDelay(100, () -> {
            verifyTracks(h, rails);
            int spent = SUPPLY - player.getInventory().countItem(track.asItem());
            h.assertTrue(spent == rails.size(), "wrong shaped rail cost");
            System.out.println("Rail shapes: both diagonals, crossing, slope OK, spent=" + spent);
            h.succeed();
        });
    }
}
