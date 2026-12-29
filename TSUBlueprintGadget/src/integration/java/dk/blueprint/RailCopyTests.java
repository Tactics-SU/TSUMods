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

    @GameTest(template = "empty", batch = "coldgrade", timeoutTicks = 1480)
    public static void coldGrade(GameTestHelper h) {
        var track = trackBlock();
        var state = track.defaultBlockState().setValue(TrackBlock.HAS_BE, true)
                .setValue(TrackBlock.SHAPE, TrackShape.XO);
        var end = new BlockPos(256, 40, 0);
        var up = new Vec3(0, 1, 0);
        var arc = new RailPlan.Arc(
                new RailPlan.End(BlockPos.ZERO, new Vec3(.5, -.5, 0), new Vec3(1, 0, 0), up),
                new RailPlan.End(end, new Vec3(-.5, -.5, 0), new Vec3(-1, 0, 0), up),
                TrackMaterial.ANDESITE.id.toString(), false, 0, 0, new RailPlan.Grade(4, 48 | 2 << 8 | 65 << 24));
        var cells = new java.util.ArrayList<StatePos>();
        for (var pos : BlockPos.betweenClosed(BlockPos.ZERO, end))
            cells.add(new StatePos(pos.equals(BlockPos.ZERO) || pos.equals(end) ? state : Blocks.AIR.defaultBlockState(),
                    pos.immutable()));
        var plan = new RailPlan(cells, java.util.List.of(arc));
        var raw = new CompoundTag();
        RailPlan.save(plan, raw);
        var damaged = raw.copy();
        var bytes = damaged.getByteArray(RailPlan.KEY);
        bytes[bytes.length - 5] = 9;
        damaged.putByteArray(RailPlan.KEY, bytes);
        var blocked = RailPlan.load(damaged, cells);
        h.assertTrue(RailPlan.blocked(blocked), "accepted unknown profile");
        var saved = new CompoundTag();
        RailPlan.save(blocked, saved);
        h.assertTrue(damaged.equals(saved), "lost unsupported profile");
        if (!net.neoforged.fml.ModList.get().isLoaded("tsulongtracks")) {
            h.assertTrue(RailPlan.blocked(RailPlan.load(raw, cells)), "grade without Long Tracks");
            h.succeed();
            return;
        }
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "ColdGrade");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var row = new CompoundTag();
        row.putString("id", java.util.UUID.randomUUID().toString());
        row.putString("name", "Cold grade");
        new GadgetStorage(tool, BG2Data.get(player.server.overworld())).activate(row, plan);
        var a = h.absolutePos(new BlockPos(2, 20, 2));
        var b = a.offset(end);
        player.setPos(a.getCenter().add(0, 0, -2));
        var cost = CreateTracks.curve(arc, a).getTrackItemCost() + 2;
        for (int n = cost; n > 0; n -= 64) player.getInventory().add(new ItemStack(track, Math.min(n, 64)));
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        GadgetNBT.setAnchorPos(tool, a.below());
        h.assertTrue(!level.hasChunkAt(b), "distant endpoint already loaded");
        tool.use(level, player, InteractionHand.MAIN_HAND);
        h.assertTrue(!level.hasChunkAt(b), "synchronous chunk load");
        h.assertTrue(RailChunks.cancel(player, tool), "no pending preparation");
        h.assertTrue(player.getInventory().countItem(track.asItem()) == cost, "cancel charged materials");
        GadgetNBT.setAnchorPos(tool, a.below());
        tool.use(level, player, InteractionHand.MAIN_HAND);
        h.succeedWhen(() -> {
            h.assertTrue(level.hasChunkAt(b) && connected(level, a, b) && connected(level, b, a), "cold paste missing " + level.getBlockState(a) + " far=" + level.hasChunkAt(b) + " count=" + player.getInventory().countItem(track.asItem()));
            h.assertTrue(player.getInventory().countItem(track.asItem()) == 0, "cold placement cost");
            System.out.println("Cold grade 256x40 PASSED");
        });
    }

    private static void checkGrades(GameTestHelper h) {
        var materials = new java.util.ArrayList<TrackMaterial>();
        materials.add(TrackMaterial.ANDESITE);
        if (net.neoforged.fml.ModList.get().isLoaded("railways")) {
            for (var gauge : java.util.List.of("oak", "oak_narrow", "oak_wide")) {
                var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("railways:track_" + gauge));
                materials.add(TrackMaterial.ALL.values().stream().filter(m -> m.getBlock() == block)
                        .findFirst().orElseThrow());
            }
        }
        var diagonal = new Vec3(1, 0, 1);
        var axis = TrackShape.PD.getAxes().getFirst();
        var diag = axis.x * axis.z > 0 ? TrackShape.PD : TrackShape.ND;
        for (var material : materials) for (int angle : new int[]{0, 45, 90}) for (int rise : new int[]{-10, 10}) {
            var a = BlockPos.ZERO;
            var b = a.offset(angle == 45 ? 116 : 90, rise, angle == 45 ? 48 : 90);
            var from = angle == 0 ? diagonal : new Vec3(1, 0, 0);
            var to = angle == 90 ? new Vec3(0, 0, -1) : diagonal.reverse();
            var track = (TrackBlock) material.getBlock();
            var start = track.defaultBlockState().setValue(TrackBlock.HAS_BE, true)
                    .setValue(TrackBlock.SHAPE, angle == 0 ? diag : TrackShape.XO);
            var end = start.setValue(TrackBlock.SHAPE, angle == 90 ? TrackShape.ZO : diag);
            var up = new Vec3(0, 1, 0);
            var arc = new RailPlan.Arc(new RailPlan.End(a,
                    track.getCurveStart(h.getLevel(), a, start, from).subtract(a.getCenter()), from.normalize(), up),
                    new RailPlan.End(b, track.getCurveStart(h.getLevel(), b, end, to).subtract(b.getCenter()), to.normalize(), up),
                    material.id.toString(), false, 0, 0, new RailPlan.Grade(4, 48 | 2 << 8 | 65 << 24));
            var cells = new java.util.ArrayList<>(java.util.List.of(new StatePos(start, a), new StatePos(end, b)));
            var tag = new CompoundTag();
            RailPlan.save(new RailPlan(cells, java.util.List.of(arc)), tag);
            var restored = RailPlan.load(tag, cells);
            h.assertTrue(restored instanceof RailPlan plan && plan.arcs.equals(java.util.List.of(arc)),
                    "grade " + angle + "/" + rise + " " + material.id);
            var curve = CreateTracks.curve(arc, a);
            var rotated = CreateTracks.curve(arc.rotate(), a);
            h.assertTrue(curve.getMaterial() == material && rotated.getMaterial() == material, "wrong gauge");
            for (int i = 0; i <= 16; i++) {
                var point = curve.getPosition(i / 16d);
                h.assertTrue(rotated.getPosition(i / 16d).distanceTo(new Vec3(1 - point.z, point.y, point.x)) < .001,
                        "rotated smart turn");
            }
        }
        System.out.println("Grade turns PASSED materials=" + materials.size());
    }

    @GameTest(template = "empty", batch = "smartgrade", timeoutTicks = 160)
    public static void smartGrade(GameTestHelper h) throws Exception {
        if (!net.neoforged.fml.ModList.get().isLoaded("tsulongtracks")) {
            h.succeed();
            return;
        }
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "SmartGrade");
        checkGrades(h);
        var track = trackBlock();
        // The long span extends beyond the test template. Keep it above other rail fixtures.
        var a = h.absolutePos(new BlockPos(1, 86, 1));
        var b = a.offset(25, 3, 0);
        var from = a.south(OFFSET);
        var to = b.south(OFFSET);
        var release = keepTicking(level, from, to);
        var state = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO)
                .setValue(TrackBlock.HAS_BE, true);
        for (var pos : java.util.List.of(a, b)) {
            level.setBlockAndUpdate(pos, state);
            level.setBlockAndUpdate(pos.south(OFFSET).below(), Blocks.STONE.defaultBlockState());
        }
        var east = new Vec3(1, 0, 0);
        var up = new Vec3(0, 1, 0);
        var base = new BezierConnection(Couple.create(a, b),
                Couple.create(track.getCurveStart(level, a, state, east),
                        track.getCurveStart(level, b, state, east.reverse())),
                Couple.create(east, east.reverse()), Couple.create(up, up), true, false, TrackMaterial.ANDESITE);
        var nbt = base.write(a);
        int settings = 12 | (2 << 8) | (6 << 24);
        // A 256-block horizontal run with a drop exceeds the old 3D limit.
        var cells = new java.util.ArrayList<StatePos>();
        var arcs = new java.util.ArrayList<RailPlan.Arc>();
        for (int version = 0; version <= 4; version++) {
            var start = BlockPos.ZERO.south(version);
            var end = start.offset(256, 40, 0);
            cells.add(new StatePos(state, start));
            cells.add(new StatePos(state, end));
            arcs.add(new RailPlan.Arc(
                    new RailPlan.End(start, new Vec3(.5, -.4375, 0), east, up),
                    new RailPlan.End(end, new Vec3(-.5, -.4375, 0), east.reverse(), up),
                    TrackMaterial.ANDESITE.id.toString(), false, 0, 0,
                    version == 0 ? null : new RailPlan.Grade(version, version >= 3 ? settings : 0)));
        }
        var mixed = new CompoundTag();
        RailPlan.save(new RailPlan(cells, arcs), mixed);
        h.assertTrue(RailPlan.load(mixed, cells) instanceof RailPlan restored && restored.arcs.equals(arcs),
                "long span or mixed profiles lost");
        nbt.putInt("LongTracksGradeV4", settings);
        var source = new BezierConnection(nbt, a);
        h.assertTrue(source.write(a).getInt("LongTracksGradeV4") == settings, "invalid source grade");
        ((TrackBlockEntity) level.getBlockEntity(a)).addConnection(source);
        ((TrackBlockEntity) level.getBlockEntity(b)).addConnection(source.secondary());
        copyAndPaste(h, player, track, a, b, Map.of(a, TrackShape.XO, b, TrackShape.XO));
        h.runAfterDelay(100, () -> {
            var forward = ((TrackBlockEntity) level.getBlockEntity(from)).getConnections().get(to);
            var reverse = ((TrackBlockEntity) level.getBlockEntity(to)).getConnections().get(from);
            h.assertTrue(forward != null && reverse != null && graphHasCurve(from, to), "missing grade");
            h.assertTrue(forward.write(from).getInt("LongTracksGradeV4") == settings
                    && reverse.write(to).getInt("LongTracksGradeV4") == settings, "lost settings");
            for (int i = 0; i <= 32; i++) {
                var expected = source.getPosition(i / 32d).add(0, 0, OFFSET);
                h.assertTrue(forward.getPosition(i / 32d).distanceTo(expected) < .001
                        && reverse.getPosition(1 - i / 32d).distanceTo(expected) < .001, "changed grade");
            }
            h.assertTrue(SUPPLY - player.getInventory().countItem(track.asItem())
                    == 2 + source.getTrackItemCost(), "grade cost");
            release.run();
            var tool = player.getMainHandItem();
            var data = BG2Data.get(level.getServer().overworld());
            var inventory = new TemplateInventory(tool, data, new GadgetStorage(tool, data));
            var row = new CompoundTag();
            row.putString("name", "Grade");
            player.getInventory().add(new ItemStack(net.minecraft.world.item.Items.PAPER));
            h.assertTrue(inventory.export(player, row, data.getCopyPasteListAsNBTMap(GadgetNBT.getUUID(tool), false),
                    new CompoundTag()), "grade paper export");
            var paper = player.getInventory().items.stream().filter(s -> s.is(Registration.Template.get()))
                    .findFirst().orElseThrow();
            var model = inventory.templateData(paper);
            h.assertTrue(BG2Data.statePosListFromNBTMapArray(model) instanceof RailPlan saved
                    && saved.arcs.getFirst().grade().settings() == settings, "grade paper import");
            System.out.println("Smart grade V4 PASSED");
            h.succeed();
        });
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

    @GameTest(template = "empty", batch = "railcopy", timeoutTicks = 430)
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
            System.out.println("Rail shortage: no free or one-sided curve");
            player.getInventory().add(new ItemStack(track, 7));
            var gadget = player.getMainHandItem();
            GadgetNBT.setAnchorPos(gadget, last.below());
            gadget.use(level, player, InteractionHand.MAIN_HAND);
        });
        h.runAfterDelay(315, () -> {
            var last = target.east(29);
            var from = last.south(2);
            var to = last.offset(-5, 0, 7);
            h.assertTrue(connected(level, from, to) && connected(level, to, from), "repair missing");
            h.assertTrue(player.getInventory().countItem(track.asItem()) == 0, "repair price");
            var gadget = player.getMainHandItem();
            ((Blueprint.Gadget) gadget.getItem()).undo(level, player, gadget);
        });
        h.runAfterDelay(345, () -> {
            var last = target.east(29);
            var from = last.south(2);
            var to = last.offset(-5, 0, 7);
            h.assertTrue(!connected(level, from, to) && !connected(level, to, from)
                    && level.getBlockState(from).is(track) && level.getBlockState(to).is(track), "repair undo");
            h.assertTrue(player.getInventory().countItem(track.asItem()) == 7, "repair refund");
            var gadget = player.getMainHandItem();
            GadgetNBT.setAnchorPos(gadget, last.below());
            gadget.use(level, player, InteractionHand.MAIN_HAND);
        });
        h.runAfterDelay(370, () -> {
            player.getInventory().add(new ItemStack(track, 7));
            var gadget = player.getMainHandItem();
            GadgetNBT.setAnchorPos(gadget, target.east(29).below());
            gadget.use(level, player, InteractionHand.MAIN_HAND);
        });
        h.runAfterDelay(395, () -> {
            var last = target.east(29);
            h.assertTrue(connected(level, last.south(2), last.offset(-5, 0, 7)), "second repair missing");
            h.assertTrue(player.getInventory().countItem(track.asItem()) == 7, "duplicate payment");
            for (var chunk : forced) level.setChunkForced(chunk.x, chunk.z, false);
            System.out.println("Repair, undo and repeat PASSED");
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
        if (captured instanceof RailPlan plan && plan.arcs.getFirst().grade() != null) {
            var tag = BG2Data.statePosListToNBTMapArray(plan);
            var code = new ShareCode("Grade", tag).encode(level);
            var decoded = ShareCode.decode(code, level).data();
            var moved = PasteOrigin.move(decoded, plan.size() - 1);
            var transformed = BlueprintTransform.RIGHT.apply(BlueprintTransform.X.apply(moved));
            var result = (RailPlan) BG2Data.statePosListFromNBTMapArray(transformed);
            var preview = new RailPreview(result);
            preview.update(result, result, (s, n) -> {});
            h.assertTrue(plan.arcs.getFirst().grade().equals(RailPlan.Grade.from(
                    preview.visible.getFirst().write(BlockPos.ZERO))), "lost grade in preview");
        }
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
                "unexpected track positions " + captured.stream().filter(s -> s.state.is(track)).map(s -> s.pos).toList());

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
