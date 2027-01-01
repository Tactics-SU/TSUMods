package dk.tracks.infrastructure.minecraft;

import dk.tracks.domain.ChunkCoverage;
import dk.tracks.infrastructure.create.ArcGraph;
import dk.tracks.infrastructure.mixin.CacheAccess;
import dk.tracks.infrastructure.mixin.DistanceAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;
import java.util.function.LongPredicate;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.SortedArraySet;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class ArcTickets {
    public static final TicketType<ChunkPos> ARC =
            TicketType.create("tsulongtracks:arc", Comparator.comparingLong(ChunkPos::toLong), 40);
    private final Map<ServerLevel, LongSet> held = new IdentityHashMap<>();
    private final ArcGraph graph = new ArcGraph();

    public void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            held.remove(level);
            graph.clear();
        }
    }

    public void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        boolean refresh = server.getTickCount() % TrackConfig.refreshTicks() == 0;
        Map<ServerLevel, List<long[]>> arcs = graph.update(server, refresh, TrackConfig.scanBudget());
        // Renew tickets even while the next graph snapshot is still being built.
        if (!refresh) {
            return;
        }

        for (ServerLevel level : server.getAllLevels()) {
            if (!arcs.containsKey(level) && !held.containsKey(level)) {
                continue;
            }
            refresh(level, arcs.getOrDefault(level, List.of()));
        }
    }

    private void refresh(ServerLevel level, List<long[]> arcs) {
        ServerChunkCache cache = level.getChunkSource();
        LongSet active = externalChunks(cache);
        LongSet wanted = new LongOpenHashSet();
        LongPredicate external = active::contains;
        LongConsumer request = wanted::add;
        for (long[] path : arcs) {
            ChunkCoverage.needed(path, external, request);
        }
        var previous = held.getOrDefault(level, LongSet.of());
        if (TrackConfig.debugLogging() && !previous.equals(wanted)) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[tsulongtracks] dimension={} arcs={} externalChunks={} tickets={} -> {}",
                    level.dimension().location(), arcs.size(), active.size(), previous.size(), wanted.size());
        }
        for (long key : previous) {
            if (!wanted.contains(key)) {
                var pos = new ChunkPos(key);
                cache.removeRegionTicket(ARC, pos, 0, pos);
            }
        }
        for (long key : wanted) {
            var pos = new ChunkPos(key);
            cache.addRegionTicket(ARC, pos, 0, pos);
        }
        if (wanted.isEmpty()) {
            held.remove(level);
        } else {
            held.put(level, wanted);
        }
    }

    private static LongSet externalChunks(ServerChunkCache cache) {
        DistanceManager manager = ((CacheAccess) cache).longTracks$manager();
        Long2ObjectMap<SortedArraySet<Ticket<?>>> tickets = ((DistanceAccess) manager).longTracks$tickets();
        LongSet active = new LongOpenHashSet();
        int full = ChunkLevel.byStatus(FullChunkStatus.FULL);
        for (var entry : tickets.long2ObjectEntrySet()) {
            for (Ticket<?> ticket : entry.getValue()) {
                if (ticket.getType() == ARC) {
                    continue;
                }
                // Ticket levels increase by one per chunk in Chebyshev distance.
                int radius = full - ticket.getTicketLevel();
                int x = ChunkPos.getX(entry.getLongKey()), z = ChunkPos.getZ(entry.getLongKey());
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        active.add(ChunkPos.asLong(x + dx, z + dz));
                    }
                }
                break; // Sorted by increasing ticket level.
            }
        }
        return active;
    }
}
