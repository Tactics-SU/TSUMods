package dk.blueprint;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.*;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.*;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class JunctionTests {
    private static final int OFFSET = 32;
    private static final Vec3 EAST = new Vec3(1, 0, 0);
    private static final Vec3 UP = new Vec3(0, 1, 0);

    private record Turn(BlockPos a, Vec3 start, BlockPos b, Vec3 end) {}

    private static BlockPos rotate(BlockPos origin, int x, int z, int turns) {
        for (int i = 0; i < turns; i++) {
            int nx = 24 - z;
            z = x;
            x = nx;
        }
        return origin.offset(x, 0, z);
    }

    private static Vec3 axis(int i) {
        return switch (i % 4) {
            case 0 -> EAST;
            case 1 -> new Vec3(0, 0, 1);
            case 2 -> EAST.scale(-1);
            default -> new Vec3(0, 0, -1);
        };
    }

    @GameTest(template = "empty", batch = "junction", timeoutTicks = 500)
    public static void fourWay(GameTestHelper h) throws Exception {
        var origin = h.absolutePos(new BlockPos(1, 16, 1));
        var rails = new LinkedHashMap<BlockPos, TrackShape>();
        var turns = new ArrayList<Turn>();
        for (int i = 0; i <= 24; i++) {
            for (int lane : List.of(10, 14)) {
                boolean cross = i == 10 || i == 14;
                rails.put(origin.offset(i, 0, lane), cross ? TrackShape.CR_O : TrackShape.XO);
                rails.put(origin.offset(lane, 0, i), cross ? TrackShape.CR_O : TrackShape.ZO);
            }
        }
        for (int i = 0; i < 4; i++) {
            var a = rotate(origin, 3, 14, i);
            turns.add(new Turn(a, axis(i), rotate(origin, 10, 21, i), axis(i + 3)));
            turns.add(new Turn(a, axis(i), rotate(origin, 14, 3, i), axis(i + 1)));
        }
        run(h, origin, origin.offset(24, 0, 24), rails, turns);
    }

    @GameTest(template = "empty", batch = "incline", timeoutTicks = 500)
    public static void rise(GameTestHelper h) throws Exception {
        var origin = h.absolutePos(new BlockPos(1, 24, 1));
        var rails = new LinkedHashMap<BlockPos, TrackShape>();
        for (int i = 0; i < 3; i++) {
            rails.put(origin.east(i), TrackShape.XO);
            rails.put(origin.offset(18 + i, 3, 0), TrackShape.XO);
        }
        var ramp = new Turn(origin.east(2), EAST, origin.offset(18, 3, 0), EAST.scale(-1));
        run(h, origin, origin.offset(20, 3, 0), rails, List.of(ramp));
    }

    private static void run(GameTestHelper h, BlockPos start, BlockPos end,
            Map<BlockPos, TrackShape> rails, List<Turn> turns) throws Exception {
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "RailNetwork");
        var track = TrackMaterial.ANDESITE.getBlock();
        // The structure is one block wide, but the second rail yard spans several chunks.
        // BG2's render blocks require ticking chunks before Create can register the tracks.
        var forced = new HashSet<net.minecraft.world.level.ChunkPos>();
        for (var point : rails.keySet()) {
            for (var p : List.of(point, point.south(OFFSET))) {
                var chunk = new net.minecraft.world.level.ChunkPos(p);
                if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
            }
        }
        var ends = new HashSet<BlockPos>();
        for (var t : turns) {
            ends.add(t.a);
            ends.add(t.b);
        }
        rails.forEach((p, shape) -> {
            level.setBlockAndUpdate(p.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(p.south(OFFSET).below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(p, track.defaultBlockState().setValue(TrackBlock.SHAPE, shape)
                    .setValue(TrackBlock.HAS_BE, ends.contains(p)));
        });
        int cost = rails.size();
        for (var t : turns) {
            var c = new BezierConnection(Couple.create(t.a, t.b),
                    Couple.create(track.getCurveStart(level, t.a, level.getBlockState(t.a), t.start),
                            track.getCurveStart(level, t.b, level.getBlockState(t.b), t.end)),
                    Couple.create(t.start, t.end), Couple.create(UP, UP), true, false,
                    TrackMaterial.ANDESITE);
            ((TrackBlockEntity) level.getBlockEntity(t.a)).addConnection(c);
            ((TrackBlockEntity) level.getBlockEntity(t.b)).addConnection(c.secondary());
            cost += c.getTrackItemCost();
        }
        for (var t : turns) {
            h.assertTrue(connection(level, t.a, t.b) != null && connection(level, t.b, t.a) != null,
                    "invalid source turn " + t);
        }
        int expected = cost;
        RailCopyTests.copyAndPaste(h, player, track, start, end, rails, OFFSET);
        for (int i = 0; i < 5; i++) player.getInventory().add(new ItemStack(track, 64));
        h.runAfterDelay(360, () -> {
            int spent = 352 - player.getInventory().countItem(track.asItem());
            System.out.println("Network: rails=" + rails.size() + " curves=" + turns.size()
                    + " cost=" + spent + "/" + expected);
            rails.forEach((p, shape) -> {
                var state = level.getBlockState(p.south(OFFSET));
                h.assertTrue(state.is(track) && state.getValue(TrackBlock.SHAPE) == shape,
                        "wrong track " + p.subtract(start) + " got " + state);
            });
            for (var t : turns) {
                var a = t.a.south(OFFSET);
                var b = t.b.south(OFFSET);
                var orig = connection(level, t.a, t.b);
                var copy = connection(level, a, b);
                h.assertTrue(orig != null && copy != null && connection(level, b, a) != null,
                        "lost connection " + t);
                for (int i = 0; i <= 16; i++) {
                    var point = orig.getPosition(i / 16d).add(0, 0, OFFSET);
                    h.assertTrue(point.distanceTo(copy.getPosition(i / 16d)) < .001, "curve changed");
                }
            }
            h.assertTrue(spent == expected, "wrong cost");
            for (int shift : List.of(0, OFFSET)) {
                var base = start.south(shift);
                int paths = 0;
                if (turns.size() == 1) {
                    var lo = base;
                    var hi = end.south(shift);
                    if (route(level, lo, EAST.scale(-1), hi, EAST)) paths++;
                    if (route(level, hi, EAST, lo, EAST.scale(-1))) paths++;
                } else {
                    for (int i = 0; i < 4; i++) for (int j : List.of(0, 1, 3)) {
                        if (route(level, rotate(base, 0, 14, i), axis(i + 2),
                                rotate(base, 24, 14, i + j), axis(i + j))) paths++;
                    }
                }
                System.out.println("Network: shift=" + shift + " paths=" + paths);
                h.assertTrue(paths == (turns.size() == 1 ? 2 : 12), "disconnected graph shift=" + shift);
            }
            for (var chunk : forced) level.setChunkForced(chunk.x, chunk.z, false);
            h.succeed();
        });
    }

    private static BezierConnection connection(ServerLevel level, BlockPos a, BlockPos b) {
        return level.getBlockEntity(a) instanceof TrackBlockEntity te ? te.getConnections().get(b) : null;
    }

    // Follow directed edges as a train would, with no U-turns at the junctions.
    private static boolean route(ServerLevel level, BlockPos a, Vec3 entry, BlockPos b, Vec3 exit) {
        var track = TrackMaterial.ANDESITE.getBlock();
        var start = new TrackNodeLocation(track.getCurveStart(level, a, level.getBlockState(a), entry)).in(level);
        var end = new TrackNodeLocation(track.getCurveStart(level, b, level.getBlockState(b), exit)).in(level);
        for (var graph : Create.RAILWAYS.getGraphs(level, start)) {
            var from = graph.locateNode(start);
            var to = graph.locateNode(end);
            if (from == null || to == null) continue;
            var queue = new ArrayDeque<>(graph.getConnectionsFrom(from).values());
            var seen = new HashSet<TrackEdge>();
            while (!queue.isEmpty()) {
                var edge = queue.removeFirst();
                if (!seen.add(edge)) continue;
                if (edge.node2 == to) return true;
                for (var next : graph.getConnectionsFrom(edge.node2).values())
                    if (edge.canTravelTo(next)) queue.addLast(next);
            }
        }
        return false;
    }
}
