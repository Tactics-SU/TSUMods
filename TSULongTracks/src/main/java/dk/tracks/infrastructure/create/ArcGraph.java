package dk.tracks.infrastructure.create;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.BezierConnection;
import dk.tracks.application.NetworkScan;
import dk.tracks.domain.ChunkCoverage;
import dk.tracks.domain.GradeSettings;
import dk.tracks.domain.HorizontalTurn;
import dk.tracks.domain.SmartGrade;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** Snapshot of the live Create network. Drop cached paths when connections disappear or a level unloads. */
public final class ArcGraph {
    private Map<BezierConnection, long[]> paths = new IdentityHashMap<>();

    private NetworkScan<TrackGraph, TrackNodeLocation, TrackEdge> scan;
    private Map<BezierConnection, long[]> next;
    private Map<ServerLevel, List<long[]>> pending;
    private Map<ServerLevel, List<long[]>> completed = Map.of();

    public void clear() {
        paths.clear();
        completed = Map.of();
        discard();
    }

    private void discard() {
        scan = null;
        pending = null;
        next = null;
    }

    public Map<ServerLevel, List<long[]>> update(MinecraftServer server, boolean start, int budget) {
        if (scan == null && start) {
            scan = new NetworkScan<>(Create.RAILWAYS.trackNetworks.values(), TrackGraph::getNodes,
                    (graph, node) -> graph.getConnectionsFrom(graph.locateNode(node)).values());
            next = new IdentityHashMap<>();
            pending = new IdentityHashMap<>();
        }
        if (scan != null) {
            NetworkScan.Status status = scan.advance(budget, (node, edge) -> collect(server, node, edge));
            if (status == NetworkScan.Status.COMPLETE) {
                paths = next;
                completed = pending;
            }
            if (status != NetworkScan.Status.BUSY) {
                discard();
            }
        }
        return completed;
    }

    private void collect(MinecraftServer server, TrackNodeLocation node, TrackEdge edge) {
        if (!edge.isTurn()) {
            return;
        }
        BezierConnection curve = edge.getTurn();
        BlockPos a = curve.bePositions.getFirst();
        BlockPos b = curve.bePositions.getSecond();
        if (a.compareTo(b) >= 0 || a.distSqr(b) > GradeSettings.MAX_CHORD_SQUARED) {
            return;
        }
        ServerLevel level = server.getLevel(node.getDimension());
        if (level == null) {
            return;
        }
        long[] path = paths.get(curve);
        if (path == null) {
            path = chunks(curve).toLongArray();
        }
        next.put(curve, path);
        if (path.length > 1) {
            pending.computeIfAbsent(level, k -> new ArrayList<>()).add(path);
        }
    }

    public static LongSet chunks(BezierConnection curve) {
        LongSet path = new LongOpenHashSet();
        for (BlockPos pos : curve.bePositions) {
            path.add(new ChunkPos(pos).toLong());
        }
        Vec3 a = curve.starts.getFirst();
        Vec3 b = curve.starts.getSecond();
        SmartGrade grade = CurveGrades.of(curve);
        if (grade != null && grade.turnShape().isPresent()) {
            HorizontalTurn.Shape shape = grade.turnShape().get();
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
