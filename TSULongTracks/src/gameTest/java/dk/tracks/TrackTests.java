package dk.tracks;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackPlacement;
import com.simibubi.create.content.trains.track.TrackShape;
import dk.tracks.application.GradeFormat;
import dk.tracks.application.GradePlanner;
import dk.tracks.domain.GradeSettings;
import dk.tracks.domain.SmartGrade;
import dk.tracks.infrastructure.create.ArcGraph;
import dk.tracks.infrastructure.create.CurveGrades;
import dk.tracks.infrastructure.minecraft.ArcTickets;
import dk.tracks.infrastructure.minecraft.PlayerGrades;
import dk.tracks.infrastructure.mixin.CacheAccess;
import dk.tracks.infrastructure.mixin.DistanceAccess;
import dk.tracks.presentation.network.SettingsPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("tsulongtracks")
@PrefixGameTestTemplate(false)
public class TrackTests {
    private static void verifyGrade(GameTestHelper h, BezierConnection curve) {
        SmartGrade g = CurveGrades.of(curve);
        h.assertTrue(g != null, "missing smart profile");
        System.out.println("GRADE drop=" + g.drop + " run=" + g.span + " transitions=" + g.entrance + "/" + g.exit
                + " heights=" + g.firstDrop() + "/" + g.lastDrop() + " middle=" + g.middleDrop() + "/"
                + g.middleRun());
        var a = curve.starts.getFirst();
        var b = curve.starts.getSecond();
        var reverse = curve.secondary();
        var copy = new BezierConnection(curve.write(BlockPos.ZERO), BlockPos.ZERO);
        var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        curve.write(buf);
        var packet = new BezierConnection(buf);
        h.assertTrue(buf.readableBytes() == 0, "buffer size");
        buf.release();
        for (var c : java.util.List.of(reverse, curve.clone(), copy, packet)) {
            h.assertTrue(CurveGrades.of(c) != null && CurveGrades.of(c).version == g.version
                            && CurveGrades.of(c).settings.equals(g.settings)
                            && Math.abs(c.getLength() - g.length) < 1e-6,
                    "lost grade");
        }
        var previous = a;
        // Chords between successive samples slightly underestimate arc length.
        double tolerance = g.turnShape().isEmpty() ? 1e-6 : 1e-5;
        double last = 0, x = 0;
        for (int i = 1; i <= 2000; i++) {
            double t = i / 2000d;
            var p = curve.getPosition(t);
            var step = p.subtract(previous);
            x += step.horizontalDistance();
            double slope = Math.abs(step.y) / step.horizontalDistance();
            h.assertTrue(p.distanceTo(reverse.getPosition(1 - t)) < .0001, "reverse mismatch");
            h.assertTrue(Math.abs(step.length() - g.length / 2000) < .0001, "uneven step");
            h.assertTrue(step.y <= 1e-7 && slope <= g.grade + .0001, "overshoot");
            h.assertTrue(Math.abs(last - slope) < .025, "abrupt slope");
            if (x > g.before + g.entryBend() && x < g.span - g.after - g.exitBend()) {
                double expected = g.firstDrop() + (x - g.entrance) * g.grade;
                h.assertTrue(Math.abs(a.y - p.y - expected) < tolerance, "nonlinear middle");
            }
            previous = p;
            last = slope;
        }
        h.assertTrue(previous.distanceTo(b) < 1e-7, "wrong endpoint");
        for (var segment : curve) {
            var local = curve.getPosition(curve.getSegmentT(segment.index))
                                .subtract(Vec3.atLowerCornerOf(curve.bePositions.getFirst()))
                                .add(0, .1875, 0);
            h.assertTrue(local.distanceTo(segment.position) < .0001, "sleeper mismatch");
        }
        var tag = curve.write(BlockPos.ZERO);
        tag.remove("LongTracksGradeV" + g.version);
        if (g.version == 4 && g.drop == 40) {
            var v3 = tag.copy();
            v3.putInt("LongTracksGradeV3", GradeFormat.pack(new GradeSettings(48, 2, 200, 0)));
            var previousCurve = new BezierConnection(v3, BlockPos.ZERO);
            h.assertTrue(
                    CurveGrades.of(previousCurve).version == 3
                            && CurveGrades.of(previousCurve).settings.factor() == 200,
                    "V3 geometry");
            verifyGrade(h, previousCurve);
            var v2 = tag.copy();
            v2.putBoolean("LongTracksGradeV2", true);
            var prior = new BezierConnection(v2, BlockPos.ZERO);
            var oldGrade = CurveGrades.of(prior);
            h.assertTrue(oldGrade != null && oldGrade.version == 2 && oldGrade.entrance == 20 && oldGrade.exit == 19,
                    "V2 geometry");
            verifyGrade(h, prior);
            var old = tag.copy();
            old.putBoolean("LongTracksGradeV1", true);
            var saved = new BezierConnection(old, BlockPos.ZERO);
            var legacy = CurveGrades.of(saved);
            h.assertTrue(legacy != null && legacy.version == 1 && legacy.grade == 1d / 6 && legacy.entrance == 13
                            && legacy.exit == 14,
                    "old geometry");
            verifyGrade(h, saved);
        }
        h.assertTrue(CurveGrades.of(new BezierConnection(tag, BlockPos.ZERO)) == null, "legacy changed");
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void grades(GameTestHelper h) {
        var level = h.getLevel();
        var track = (TrackBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        var player = h.makeMockPlayer(GameType.CREATIVE);
        new PlayerGrades(player).setEnabled(true);
        player.setYRot(-90);
        var state = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO);
        var custom = new GradeSettings(64, 4, 0);
        new PlayerGrades(player).request(custom);
        h.assertTrue(new PlayerGrades(player).settings().equals(GradeSettings.DEFAULT), "empty hands");
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new ItemStack(track));
        h.assertTrue(new PlayerGrades(player).holding(), "off hand");
        new SettingsPayload(0x00320207, 0).settings().ifPresent(new PlayerGrades(player)::request);
        h.assertTrue(new PlayerGrades(player).settings().equals(GradeSettings.DEFAULT), "invalid settings");
        var origin = new Vec3(0, 10, 0);
        var end = new Vec3(71, 0, 0);
        var axis = new Vec3(1, 0, 0);
        SmartGrade baseline = GradePlanner.plan(origin, end, axis, axis.scale(-1))
                .orElseThrow();
        SmartGrade forced = GradePlanner.plan(origin, end, axis, axis.scale(-1), 3, new GradeSettings(48, 2, 200, 4))
                .orElseThrow();
        h.assertTrue(baseline.ratio().equals("1:5") && forced.ratio().equals("1:4"), "preferred grade and cache");
        for (int height : new int[] {20, 40, 44, 50, 60, 61, 78, 85, 86, 102, 256}) {
            var selected = height == 78 ? custom : GradeSettings.DEFAULT;
            new PlayerGrades(player).request(selected);
            new PlayerGrades(player).setEnabled(height != 61);
            var a = new BlockPos(2000, 160, 1500 + height * 4);
            var b = a.offset(256, -height, 0);
            level.setBlockAndUpdate(a, state);
            level.setBlockAndUpdate(b, state);
            var item = new ItemStack(track);
            var east = new Vec3(1, 0, 0);
            item.set(AllDataComponents.TRACK_CONNECTING_FROM,
                    new TrackPlacement.ConnectingFrom(
                            a, east, new Vec3(0, 1, 0), track.getCurveStart(level, a, state, east)));
            TrackPlacement.tryConnect(level, player, b, state, item, false, true);
            if (height > 91) {
                h.assertTrue(!(level.getBlockEntity(a) instanceof TrackBlockEntity), "Create limit bypassed " + height);
                continue;
            }
            h.assertTrue(level.getBlockEntity(a) instanceof TrackBlockEntity, "placement failed " + height);
            var c = ((TrackBlockEntity) level.getBlockEntity(a)).getConnections().get(b);
            h.assertTrue(c != null, "missing curve " + height);
            if (height > 85 || height == 61) {
                h.assertTrue(CurveGrades.of(c) == null, "smart 1:3 limit bypassed");
                continue;
            }
            verifyGrade(h, c);
            if (height == 60) {
                var oldTag = c.write(BlockPos.ZERO);
                oldTag.remove("LongTracksGradeV4");
                oldTag.putInt("LongTracksGradeV3", GradeFormat.pack(new GradeSettings(48, 2, 200, 0)));
                h.assertTrue(CurveGrades.of(new BezierConnection(oldTag, BlockPos.ZERO)).ratio().equals("4:15"),
                        "V3 R48 slope");
                h.assertTrue(CurveGrades.of(c).ratio().equals("18:71"), "V4 automatic R48 slope");
            }
            h.assertTrue(CurveGrades.of(c).settings.equals(selected), "wrong selection");
            if (height == 78) {
                new PlayerGrades(player).request(GradeSettings.DEFAULT);
                h.assertTrue(CurveGrades.of(c).settings.equals(custom), "existing curve changed");
                verifyGrade(h, c);
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void diagonalGrades(GameTestHelper h) {
        var level = h.getLevel();
        var track = (TrackBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        var player = h.makeMockPlayer(GameType.CREATIVE);
        new PlayerGrades(player).setEnabled(true);
        for (var shape : new TrackShape[] {TrackShape.PD, TrackShape.ND}) {
            for (int sign : new int[] {1, -1}) {
                var axis = shape.getAxes().getFirst().scale(sign);
                var state = track.defaultBlockState().setValue(TrackBlock.SHAPE, shape);
                player.setYRot((float) Math.toDegrees(Math.atan2(-axis.x, axis.z)));
                var a = new BlockPos(3000, 160, 3000 + 500 * (int) axis.z + 200 * (int) axis.x);
                var b = a.offset((int) axis.x * 64, -10, (int) axis.z * 64);
                level.setBlockAndUpdate(a, state);
                level.setBlockAndUpdate(b, state);
                var item = new ItemStack(track);
                item.set(AllDataComponents.TRACK_CONNECTING_FROM,
                        new TrackPlacement.ConnectingFrom(
                                a, axis, new Vec3(0, 1, 0), track.getCurveStart(level, a, state, axis)));
                TrackPlacement.tryConnect(level, player, b, state, item, false, true);
                h.assertTrue(level.getBlockEntity(a) instanceof TrackBlockEntity, "diagonal placement " + axis);
                var curve = ((TrackBlockEntity) level.getBlockEntity(a)).getConnections().get(b);
                h.assertTrue(curve != null, "missing diagonal " + axis);
                verifyGrade(h, curve);
                var g = CurveGrades.of(curve);
                h.assertTrue(
                        Math.abs(g.span - 63 * Math.sqrt(2)) < 1e-8 && g.ratio().equals("5:32"), "diagonal profile");
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 500)
    public static void turningGrades(GameTestHelper h) {
        var level = h.getLevel();
        var track = (TrackBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        var player = h.makeMockPlayer(GameType.CREATIVE);
        new PlayerGrades(player).setEnabled(true);
        var state = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO);
        var east = new Vec3(1, 0, 0);
        int index = 0;
        for (int angle : new int[] {45, 90}) {
            for (int side : new int[] {1, -1}) {
                for (int dy : new int[] {-10, 10}) {
                    String id = angle + " side=" + side + " dy=" + dy;
                    var shape = TrackShape.ZO;
                    if (angle == 45) {
                        var axis = TrackShape.PD.getAxes().getFirst();
                        shape = axis.x * axis.z == side ? TrackShape.PD : TrackShape.ND;
                    }
                    var target = state.setValue(TrackBlock.SHAPE, shape);
                    player.setYRot(angle == 90 ? (side == 1 ? 0 : 180) : (side == 1 ? -45 : -135));
                    var a = new BlockPos(5000, 140, 1000 + 600 * index++);
                    int dx = angle == 45 ? 116 : side == 1 ? 250 : 96;
                    int dz = angle == 45 ? 48 : side == 1 ? 250 : 90;
                    var b = a.offset(dx, dy, side * dz);
                    level.setBlockAndUpdate(a, state);
                    level.setBlockAndUpdate(b, target);
                    var item = new ItemStack(track);
                    item.set(AllDataComponents.TRACK_CONNECTING_FROM,
                            new TrackPlacement.ConnectingFrom(
                                    a, east, new Vec3(0, 1, 0), track.getCurveStart(level, a, state, east)));
                    TrackPlacement.tryConnect(level, player, b, target, item, false, true);
                    // Create can insert straight blocks ahead of the actual bend.
                    var bendStart = a.east(angle == 90 ? dx - dz : 0);
                    h.assertTrue(level.getBlockEntity(bendStart) instanceof TrackBlockEntity, "turn placement " + id);
                    var curve = ((TrackBlockEntity) level.getBlockEntity(bendStart)).getConnections().get(b);
                    h.assertTrue(curve != null && CurveGrades.of(curve) != null, "missing turn " + id);
                    var downhill = dy < 0 ? curve : curve.secondary();
                    verifyGrade(h, downhill);
                    h.assertTrue(CurveGrades.plan(downhill, 3, GradeSettings.DEFAULT).isEmpty(), "legacy turn " + id);
                    SmartGrade custom = CurveGrades.plan(downhill, 4, new GradeSettings(64, 5, 0))
                            .orElseThrow();
                    h.assertTrue(custom.ratio().equals("1:5") && custom.entryBend() == 20,
                            "turn settings " + id);
                    var chunks = ArcGraph.chunks(downhill);
                    h.assertTrue(chunks.equals(ArcGraph.chunks(downhill.secondary())), "reverse chunks " + id);
                    for (int i = 0; i <= 500; i++) {
                        var point = downhill.getPosition(i / 500d);
                        h.assertTrue(chunks.contains(new ChunkPos(BlockPos.containing(point)).toLong()),
                                "missing chunk " + id);
                    }
                    var g = CurveGrades.of(curve);
                    var start = curve.starts.getFirst();
                    var end = curve.starts.getSecond();
                    h.assertTrue(g.span > end.subtract(start).horizontalDistance() && g.ratio().equals("5:32"), id);
                    if (dx == 250) {
                        h.assertTrue(g.span > 362, "arc length capped");
                    }
                    h.assertTrue(
                            g.sample(start, end, 0, true).normalize().closerThan(east, 1e-6), "start tangent " + id);
                    h.assertTrue(g.sample(start, end, 1, true)
                                         .normalize()
                                         .closerThan(curve.axes.getSecond().normalize().scale(-1), 1e-6),
                            "end tangent " + id);
                }
            }
        }
        h.succeed();
    }

    private static boolean ticket(ServerLevel level, ChunkPos pos) {
        var dm = ((CacheAccess) level.getChunkSource()).longTracks$manager();
        var set = ((DistanceAccess) dm).longTracks$tickets().get(pos.toLong());
        return set != null && set.stream().anyMatch(t -> t.getType() == ArcTickets.ARC);
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void descent(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var track = (TrackBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        var player = h.makeMockPlayer(GameType.CREATIVE);
        new PlayerGrades(player).setEnabled(true);
        player.setYRot(0);
        var a = new BlockPos(1025, 120, 1025);
        var b = a.offset(0, -40, 256);
        var start = new ChunkPos(a);
        var end = new ChunkPos(b);
        level.setChunkForced(start.x, start.z, true);
        level.setChunkForced(end.x, end.z, true);
        var state = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.ZO);
        level.setBlockAndUpdate(a, state);
        level.setBlockAndUpdate(b, state);
        var item = new ItemStack(track);
        var south = new Vec3(0, 0, 1);
        item.set(AllDataComponents.TRACK_CONNECTING_FROM,
                new TrackPlacement.ConnectingFrom(
                        a, south, new Vec3(0, 1, 0), track.getCurveStart(level, a, state, south)));
        TrackPlacement.tryConnect(level, player, b, state, item, false, true);
        h.assertTrue(level.getBlockEntity(a) instanceof TrackBlockEntity, "no descent");
        var curve = ((TrackBlockEntity) level.getBlockEntity(a)).getConnections().get(b);
        h.assertTrue(curve != null, "no full length slope");
        var path = ArcGraph.chunks(curve);
        verifyGrade(h, curve);
        var profile = CurveGrades.of(curve);
        h.assertTrue(profile != null && profile.grade == 1d / 6, "missing smart grade");
        h.assertTrue(path.size() == 17, "expected 17 slope chunks");
        var mid = new ChunkPos(a.south(128));
        h.runAfterDelay(60, () -> {
            h.assertTrue(ticket(level, mid), "missing slope ticket");
            level.destroyBlock(a, false);
        });
        h.runAfterDelay(130, () -> {
            h.assertTrue(!ticket(level, mid), "removed slope still loaded");
            level.setChunkForced(start.x, start.z, false);
            level.setChunkForced(end.x, end.z, false);
            System.out.println("Long Tracks descent PASSED");
            h.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 600)
    public static void diagonal(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var track = (TrackBlock) BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:track"));
        var player = h.makeMockPlayer(GameType.CREATIVE);
        new PlayerGrades(player).setEnabled(true);
        player.setYRot(0);
        var a = new BlockPos(-1020, 100, -1020);
        var b = a.offset(256, 0, 256);
        var start = new ChunkPos(a);
        var end = new ChunkPos(b);
        level.setChunkForced(start.x, start.z, true);
        level.setChunkForced(end.x, end.z, true);
        var state = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.XO);
        var target = state.setValue(TrackBlock.SHAPE, TrackShape.ZO);
        level.setBlockAndUpdate(a, state);
        level.setBlockAndUpdate(b, target);
        var item = new ItemStack(track);
        var east = new Vec3(1, 0, 0);
        item.set(AllDataComponents.TRACK_CONNECTING_FROM,
                new TrackPlacement.ConnectingFrom(
                        a, east, new Vec3(0, 1, 0), track.getCurveStart(level, a, state, east)));
        var bad = TrackPlacement.tryConnect(level, player, b.south(), target, item, false, true);
        var msg = bad.getClass().getDeclaredField("message");
        msg.setAccessible(true);
        h.assertTrue(String.valueOf(msg.get(bad)).contains("too_far"), "256x257 should fail: " + msg.get(bad));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, item);
        var standard = new GradeSettings(48, 2, 200, 0, 256);
        for (int dy : new int[] {0, 85, 91, 256}) {
            h.assertTrue(standard.permits(a, a.offset(256, -dy, 0)), "XZ cap should ignore height");
            h.assertTrue(!standard.permits(a, a.offset(256, -dy, 1)), "XZ diagonal exceeds cap");
        }
        h.assertTrue(!standard.permits(a, a.offset(256, -257, 0)), "global cap must include height");
        var limit = new GradeSettings(48, 0, 128);
        new PlayerGrades(player).request(limit);
        for (boolean extended : new boolean[] {false, true}) {
            var over = TrackPlacement.tryConnect(level, player, a.offset(129, 1, 0), state, item, false, extended);
            h.assertTrue(String.valueOf(msg.get(over)).contains("too_far"), "horizontal personal cap");
            var diagonal = TrackPlacement.tryConnect(level, player, b, target, item, false, extended);
            h.assertTrue(String.valueOf(msg.get(diagonal)).contains("too_far"), "diagonal personal cap");
        }
        h.assertTrue(new PlayerGrades(player).settings().equals(limit), "limit missing");
        new SettingsPayload(GradeFormat.pack(standard), 363).settings().ifPresent(new PlayerGrades(player)::request);
        h.assertTrue(new PlayerGrades(player).settings().equals(limit), "invalid limit accepted");
        new PlayerGrades(player).request(GradeSettings.DEFAULT);
        var result = TrackPlacement.tryConnect(level, player, b, target, item, false, true);
        h.assertTrue(level.getBlockEntity(a) instanceof TrackBlockEntity, "256x256 failed: " + msg.get(result));
        var curve = ((TrackBlockEntity) level.getBlockEntity(a)).getConnections().get(b);
        h.assertTrue(curve != null, "Missing connection: " + msg.get(result));
        var path = ArcGraph.chunks(curve);
        var middle = new ChunkPos(BlockPos.containing(curve.getPosition(.5)));
        for (int i = 0; i <= 10000; i++) {
            var point = BlockPos.containing(curve.getPosition(i / 10000.0));
            h.assertTrue(path.contains(new ChunkPos(point).toLong()), "missed " + point);
        }
        h.runAfterDelay(50, () -> {
            h.assertTrue(ticket(level, middle), "endpoint activation failed");
            level.setChunkForced(start.x, start.z, false);
            level.setChunkForced(end.x, end.z, false);
        });
        h.runAfterDelay(110, () -> {
            h.assertTrue(!ticket(level, middle), "self-sustaining arc");
            h.assertTrue(level.getChunkSource().getChunkNow(start.x, start.z) == null, "start still loaded");
            level.setChunkForced(middle.x, middle.z, true);
        });
        h.runAfterDelay(190, () -> {
            h.assertTrue(ticket(level, start) && ticket(level, end), "middle activation failed");
            for (long key : path) {
                var chunk = new ChunkPos(key);
                h.assertTrue(level.getChunkSource().getChunkNow(chunk.x, chunk.z) != null, "not loaded " + chunk);
            }
            level.setChunkForced(middle.x, middle.z, false);
        });
        h.runAfterDelay(250, () -> {
            for (long key : path) {
                h.assertTrue(!ticket(level, new ChunkPos(key)), "leaked ticket");
            }
            System.out.println("Long Tracks diagonal PASSED: " + path.size() + " chunks");
            h.succeed();
        });
    }
}
