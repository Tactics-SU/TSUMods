package su.tactics.retrogen;

import java.util.*;
import java.util.function.ToIntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/** Detached, read-only inputs shared by all rules for a chunk. No section, registry, biome
 * holder, heightmap, generator or level is retained. All arrays are private and owned. */
final class RulesChunk {
    final ChunkPos bounds;
    final int minY, maxY;
    final long seed;
    private final char[][] sections; // uniform: one cell; otherwise YZX. 0=other, 1=air, 2+=exact host
    private final BlockState[] hosts;
    private final int[] floor = new int[256], quarts;
    private final BiomeManager zoom;

    RulesChunk(long seed, BiomeManager manager, ChunkAccess chunk, Map<Holder<Biome>, Integer> biomeIds, Set<Block> actual, Set<Block> allowedHosts) {
        bounds = chunk.getPos(); this.seed = seed;
        minY = chunk.getMinBuildHeight(); maxY = chunk.getMaxBuildHeight();
        sections = new char[chunk.getSectionsCount()][];
        Rules.require((minY & 15) == 0 && maxY - minY == sections.length * 16, "Unsupported non-section-aligned chunk");
        var eligible = new ArrayList<BlockState>();
        var codes = new IdentityHashMap<BlockState, Character>();
        java.util.function.Function<BlockState, Character> classify = state -> {
            Block type = state.getBlock(); actual.add(type);
            if (allowedHosts.contains(type)) {
                int code = 2 + eligible.size();
                Rules.require(code <= Character.MAX_VALUE && !state.isAir(), "Unsupported host state");
                eligible.add(state); return (char)code;
            }
            return (char)(state.isAir() ? 1 : 0);
        };
        for (int i = 0; i < sections.length; i++) {
            var section = chunk.getSection(i);
            var first = section.getBlockState(0,0,0);
            char code = codes.computeIfAbsent(first, classify);
            // A negative maybeHas(non-first) proves uniformity. An unused palette slot can
            // only cause a slower scan, never a false positive for presence (even in a global palette).
            if (!section.getStates().maybeHas(s -> s != first)) {
                sections[i] = new char[]{code};
            } else {
                var cells = sections[i] = new char[4096];
                var previous = first;
                for (int n = 0; n < cells.length; n++) {
                    var s = section.getBlockState(n & 15, n >> 8, (n >> 4) & 15);
                    if (s != previous) { code = codes.computeIfAbsent(s, classify); previous = s; }
                    cells[n] = code;
                }
            }
        }
        hosts = eligible.toArray(BlockState[]::new);
        // Don't prime an absent heightmap (would modify the live chunk during preview).
        var heights = chunk.getHeightmaps().stream().filter(e -> e.getKey() == Heightmap.Types.OCEAN_FLOOR)
                .map(Map.Entry::getValue).findFirst().orElseThrow(() -> new IllegalStateException("Missing FULL ocean floor heightmap"));
        for (int i = 0; i < 256; i++) floor[i] = heights.getFirstAvailable(i & 15, i >> 4);
        quarts = new int[(maxY-minY)/4 * 16];
        for (int i = 0; i < quarts.length; i++) {
            var b = chunk.getNoiseBiome((bounds.x << 2) + (i & 3), (minY >> 2) + (i >> 4), (bounds.z << 2) + ((i >> 2) & 3));
            quarts[i] = biomeIds.computeIfAbsent(b, ignored -> biomeIds.size());
        }
        // withDifferentSource creates a NEW vanilla manager copying only the actual biomeZoomSeed.
        Rules.require(manager.getClass() == BiomeManager.class, "Unaudited biome manager: " + manager.getClass().getName());
        zoom = manager.withDifferentSource((x,y,z) -> null);
    }

    boolean equivalent(RulesChunk other) {
        return bounds.equals(other.bounds) && minY==other.minY && maxY==other.maxY && seed==other.seed
                && Arrays.equals(floor,other.floor) && Arrays.equals(quarts,other.quarts)
                && Arrays.equals(hosts,other.hosts) && Arrays.deepEquals(sections,other.sections);
    }
    boolean outsideY(int y) { return y < minY || y >= maxY; }
    boolean inside(BlockPos p) {
        return (p.getX() >> 4) == bounds.x && (p.getZ() >> 4) == bounds.z && !outsideY(p.getY());
    }
    int floor(int x, int z) { return floor[((z & 15) << 4) | (x & 15)]; }
    private int cell(BlockPos p) {
        var s = sections[(p.getY() - minY) >> 4];
        return s.length == 1 ? s[0] : s[((p.getY() & 15) << 8) | ((p.getZ() & 15) << 4) | (p.getX() & 15)];
    }
    BlockState host(BlockPos p) { int n = cell(p); return n < 2 ? null : hosts[n - 2]; }
    boolean air(BlockPos p) { return !inside(p) || cell(p) == 1; }

    // Use vanilla's exact winning-quart calculation, including for attempts above/below build
    // height. Its source is called exactly once; return the local integer ID via a per-run cursor
    // rather than returning a real biome Holder to a worker. Outside X/Z is always unknown (-1).
    ToIntFunction<BlockPos> biomeLookup() {
        int[] selected = {-1};
        var lookup = zoom.withDifferentSource((x,y,z) -> {
            int row = Mth.clamp(y - (minY >> 2), 0, (quarts.length >> 4) - 1);
            selected[0] = (x >> 2) != bounds.x || (z >> 2) != bounds.z ? -1 : quarts[(row << 4) | ((z & 3) << 2) | (x & 3)];
            return null;
        });
        return p -> { lookup.getBiome(p); return selected[0]; };
    }
}
