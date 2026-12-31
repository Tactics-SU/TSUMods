package dk.tracks.infrastructure.create;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.track.BezierConnection;
import dk.tracks.domain.ChunkCoverage;
import dk.tracks.domain.GradeSettings;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** Snapshot of the live Create network. Drop cached paths when connections disappear or a level unloads. */
public final class ArcGraph {
    private Map<BezierConnection, long[]> paths = new IdentityHashMap<>();

    public void clear() {
        paths.clear();
    }

    public Map<ServerLevel, List<long[]>> scan(MinecraftServer server) {
        // Create persists this graph even when neither endpoint chunk is resident.
        Map<BezierConnection, long[]> next = new IdentityHashMap<>();
        Map<ServerLevel, List<long[]>> arcs = new IdentityHashMap<>();
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var node : graph.getNodes()) {
                for (var edge : graph.getConnectionsFrom(graph.locateNode(node)).values()) {
                    if (!edge.isTurn()) {
                        continue;
                    }
                    var curve = edge.getTurn();
                    var a = curve.bePositions.getFirst();
                    var b = curve.bePositions.getSecond();
                    if (a.compareTo(b) >= 0 || a.distSqr(b) > GradeSettings.MAX_CHORD_SQUARED) {
                        continue;
                    }
                    var level = server.getLevel(node.getDimension());
                    if (level == null) {
                        continue;
                    }
                    var path = paths.computeIfAbsent(curve, key -> chunks(key).toLongArray());
                    next.put(curve, path);
                    if (path.length > 1) {
                        arcs.computeIfAbsent(level, k -> new ArrayList<>()).add(path);
                    }
                }
            }
        }
        paths = next;
        return arcs;
    }

    public static LongSet chunks(BezierConnection curve) {
        LongSet path = new LongOpenHashSet();
        for (var pos : curve.bePositions) {
            path.add(new ChunkPos(pos).toLong());
        }
        var a = curve.starts.getFirst();
        var b = curve.starts.getSecond();
        var grade = CurveGrades.of(curve);
        if (grade != null && grade.turnShape() != null) {
            var shape = grade.turnShape();
            Vec3 high = a.y > b.y ? a : b;
            ChunkCoverage.trace(path::add, high, high.add(shape.p()), high.add(shape.q()), high.add(shape.end()));
            return path;
        }
        double h = curve.getHandleLength();
        ChunkCoverage.trace(path::add, a, a.add(curve.axes.getFirst().scale(h)),
                b.add(curve.axes.getSecond().scale(h)), b);
        return path;
    }
}
