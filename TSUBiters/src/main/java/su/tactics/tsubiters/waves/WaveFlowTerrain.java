package su.tactics.tsubiters.waves;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.HordeMarchChunks.Chunk;

/** Live adapter for fractional targets; it uses the N1 predicate, not a second notion of passability. */
final class WaveFlowTerrain {
    private WaveFlowTerrain() {}

    static LocalSweep<LevelChunk, BlockState> live(ServerLevel level, FlatTerrain flat, MarchWindow window) {
        return new LocalSweep<>(flat.bounds, flat.y, new LocalSweep.Access<>() {
            public LevelChunk full(int x, int z) { return level.getChunkSource().getChunkNow(x, z); }
            public boolean ticking(BlockPos p) { return window.ready(MarchWindow.chunk(p)) && level.isPositionEntityTicking(p); }
            public boolean insideBorder(BlockPos p) { return level.getWorldBorder().isWithinBounds(p); }
            public boolean insideSweepBorder(double minX, double minZ, double maxX, double maxZ) {
                var b = level.getWorldBorder();
                return minX >= b.getMinX() && minZ >= b.getMinZ() && maxX <= b.getMaxX() && maxZ <= b.getMaxZ();
            }
            public BlockState state(LevelChunk chunk, BlockPos p) { return chunk.getBlockState(p); }
            public boolean support(BlockState b) { return FlatTerrain.support(b); }
            public boolean air(BlockState b) { return b.isAir(); }
            public String describe(BlockState b) { return b.toString(); }
        });
    }

    static WaveFlow.Result check(LocalSweep<?, ?> sweep, double half, double height, Set<Chunk> allowed, Vec3... points) {
        // points[0] is the actual pose, [1..n] are the mandatory spine or an optional shoulder + checked rejoin.
        int last = points.length - 1;
        if (last > 1 && points[last].equals(points[last - 1])) last--;
        var result = sweep.remaining(half, height, points[0], 0, last, i -> points[i + 1], allowed, false, null);
        return new WaveFlow.Result(result.check(), result.obstruction());
    }
}
