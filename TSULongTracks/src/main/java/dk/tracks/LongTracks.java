package dk.tracks;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.track.BezierConnection;
import dk.tracks.mixin.CacheAccess;
import dk.tracks.mixin.DistanceAccess;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.*;

@Mod("tsulongtracks")
public final class LongTracks {
    static final TicketType<ChunkPos> ARC = TicketType.create("tsulongtracks:arc",
            Comparator.comparingLong(ChunkPos::toLong), 40);
    private final Map<ServerLevel, LongSet> held = new IdentityHashMap<>();
    private Map<BezierConnection, LongSet> paths = new IdentityHashMap<>();

    public LongTracks(net.neoforged.bus.api.IEventBus modBus) {
        modBus.addListener(GradeMode::register);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::unload);
    }

    private void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            held.remove(level);
            paths.clear();
        }
    }

    private void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount() % 10 != 0) return;

        // Create persists this graph even when neither endpoint chunk is resident.
        Map<BezierConnection, LongSet> next = new IdentityHashMap<>();
        Map<ServerLevel, List<LongSet>> arcs = new IdentityHashMap<>();
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var node : graph.getNodes()) {
                for (var edge : graph.getConnectionsFrom(graph.locateNode(node)).values()) {
                    if (!edge.isTurn()) continue;
                    var curve = edge.getTurn();
                    var a = curve.bePositions.getFirst();
                    var b = curve.bePositions.getSecond();
                    if (a.compareTo(b) >= 0 || a.distSqr(b) > 2 * 256 * 256) continue;
                    var level = server.getLevel(node.getDimension());
                    if (level == null) continue;
                    var path = paths.computeIfAbsent(curve, LongTracks::chunks);
                    next.put(curve, path);
                    if (path.size() > 1) arcs.computeIfAbsent(level, k -> new ArrayList<>()).add(path);
                }
            }
        }
        paths = next;
        for (var level : server.getAllLevels()) {
            if (!arcs.containsKey(level) && !held.containsKey(level)) continue;
            var cache = level.getChunkSource();
            var active = externalChunks(cache);
            LongSet wanted = new LongOpenHashSet();
            for (var path : arcs.getOrDefault(level, List.of())) {
                for (long key : path) {
                    if (!active.contains(key)) continue;
                    wanted.addAll(path);
                    break;
                }
            }
            // Never propagate our own loads into another arc at a junction.
            wanted.removeAll(active);
            for (long key : held.getOrDefault(level, LongSet.of())) {
                if (!wanted.contains(key)) {
                    var pos = new ChunkPos(key);
                    cache.removeRegionTicket(ARC, pos, 0, pos);
                }
            }
            for (long key : wanted) {
                var pos = new ChunkPos(key);
                cache.addRegionTicket(ARC, pos, 0, pos);
            }
            if (wanted.isEmpty()) held.remove(level);
            else held.put(level, wanted);
        }
    }

    private static LongSet externalChunks(ServerChunkCache cache) {
        var manager = ((CacheAccess) cache).longTracks$manager();
        var tickets = ((DistanceAccess) manager).longTracks$tickets();
        LongSet active = new LongOpenHashSet();
        int full = ChunkLevel.byStatus(FullChunkStatus.FULL);
        for (var entry : tickets.long2ObjectEntrySet()) {
            for (var ticket : entry.getValue()) {
                if (ticket.getType() == ARC) continue;
                // Ticket levels increase by one per chunk in Chebyshev distance.
                int radius = full - ticket.getTicketLevel();
                int x = ChunkPos.getX(entry.getLongKey()), z = ChunkPos.getZ(entry.getLongKey());
                for (int dx = -radius; dx <= radius; dx++)
                    for (int dz = -radius; dz <= radius; dz++)
                        active.add(ChunkPos.asLong(x + dx, z + dz));
                break; // Sorted by increasing ticket level.
            }
        }
        return active;
    }

    static LongSet chunks(BezierConnection curve) {
        LongSet path = new LongOpenHashSet();
        for (var pos : curve.bePositions) path.add(new ChunkPos(pos).toLong());
        var a = curve.starts.getFirst();
        var b = curve.starts.getSecond();
        var grade = SmartGrade.of(curve);
        if (grade != null && grade.turnShape() != null) {
            var shape = grade.turnShape();
            Vec3 high = a.y > b.y ? a : b;
            split(path, high, high.add(shape.p()), high.add(shape.q()), high.add(shape.end()), 0);
            return path;
        }
        double h = curve.getHandleLength();
        split(path, a, a.add(curve.axes.getFirst().scale(h)),
                b.add(curve.axes.getSecond().scale(h)), b, 0);
        return path;
    }

    private static long key(Vec3 v) {
        return ChunkPos.asLong(((int) Math.floor(v.x)) >> 4, ((int) Math.floor(v.z)) >> 4);
    }

    // A cubic lies inside its control polygon. Split only spans crossing a chunk
    // boundary, retaining both sides of near-corner crossings at the depth limit.
    private static void split(LongSet path, Vec3 a, Vec3 p, Vec3 q, Vec3 b, int depth) {
        long first = key(a);
        path.add(first);
        if (first == key(b) && first == key(p) && first == key(q)) return;
        if (depth == 20) {
            path.add(key(b));
            path.add(key(p));
            path.add(key(q));
            return;
        }
        var ap = a.lerp(p, .5);
        var pq = p.lerp(q, .5);
        var qb = q.lerp(b, .5);
        var left = ap.lerp(pq, .5);
        var right = pq.lerp(qb, .5);
        var mid = left.lerp(right, .5);
        split(path, a, ap, left, mid, depth + 1);
        split(path, mid, right, qb, b, depth + 1);
    }
}
