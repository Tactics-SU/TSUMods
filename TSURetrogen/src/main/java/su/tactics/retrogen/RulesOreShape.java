package su.tactics.retrogen;

import java.util.BitSet;
import java.util.Map;
import java.util.Set;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

/** Bounded equivalent of MC 1.21.1 OreFeature.place/doPlace. Keep float/double transitions,
 * sample order, containment culling, loop order and visited-index layout as in server bytecode.
 * No WorldGenLevel, BulkSectionAccess or mutable chunk sections are passed to any feature. */
final class RulesOreShape {
    record Target(Set<BlockState> hosts, BlockState output) {}
    record Ore(int size, float discard, List<Target> targets) {}

    private final RulesChunk chunk;
    private final ChunkPos bounds;
    private final Map<BlockPos, BlockState> occupied, pending;
    private final Set<BlockPos> occupiedAir; // manual API may have caller-supplied overlays
    private final ApiLimits.ShapeBudget budget;
    private final BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
    private static final Direction[] DIRECTIONS = Direction.values();

    RulesOreShape(RulesChunk chunk, Map<BlockPos, BlockState> occupied, Set<BlockPos> occupiedAir,
                  Map<BlockPos, BlockState> pending, ApiLimits.ShapeBudget budget) {
        this.chunk = chunk; bounds = chunk.bounds;
        this.occupied = occupied; this.occupiedAir = occupiedAir; this.pending = pending; this.budget = budget;
    }

    private boolean exposed(BlockPos p) {
        for (var d : DIRECTIONS) {
            neighbor.setWithOffset(p, d);
            if (!chunk.inside(neighbor)) return true;
            if (pending.containsKey(neighbor)) continue; // every new output was verified non-air
            if (occupied.containsKey(neighbor) ? occupiedAir.contains(neighbor) : chunk.air(neighbor)) return true;
        }
        return false;
    }

    private void offer(BlockPos.MutableBlockPos p, RandomSource random, Ore cfg) {
        if (!chunk.inside(p) || pending.containsKey(p) || occupied.containsKey(p)) return;
        BlockState host = chunk.host(p);
        if (host == null) return;
        for (var t : cfg.targets) {
            if (budget != null) budget.spend(1);
            // Same short-circuit/RNG order as OreFeature.canPlaceOre; tag tests already
            // evaluated for every possible host state on the server thread.
            if (t.hosts.contains(host) && (cfg.discard <= 0F || (cfg.discard < 1F && random.nextFloat() >= cfg.discard) || !exposed(p))) {
                if (budget != null) budget.output();
                pending.put(p.immutable(), t.output);
                return;
            }
        }
    }

    void vein(BlockPos origin, RandomSource random, Ore cfg) {
        float angle = random.nextFloat() * (float)Math.PI, span = cfg.size / 8F;
        int padding = Mth.ceil((cfg.size / 16F * 2F + 1F) / 2F);
        double dx = Math.sin(angle) * span, dz = Math.cos(angle) * span;
        double ax = origin.getX() + dx, bx = origin.getX() - dx;
        double az = origin.getZ() + dz, bz = origin.getZ() - dz;
        double ay = origin.getY() + random.nextInt(3) - 2, by = origin.getY() + random.nextInt(3) - 2;
        int reach = Mth.ceil(span) + padding, width = 2 * reach, height = 2 * (2 + padding);
        int x0 = origin.getX() - reach, z0 = origin.getZ() - reach, y0 = origin.getY() - 2 - padding;
        if (budget != null) budget.spend(256 + cfg.size * cfg.size);
        if (!belowFloor(x0, z0, width, y0)) return;

        double[][] spheres = new double[cfg.size][4];
        for (int i = 0; i < spheres.length; i++) {
            float t = (float)i / cfg.size;
            double scale = random.nextDouble() * cfg.size / 16.0;
            double[] s = spheres[i];
            s[0] = Mth.lerp(t, ax, bx); s[1] = Mth.lerp(t, ay, by); s[2] = Mth.lerp(t, az, bz);
            s[3] = ((Mth.sin((float)Math.PI * t) + 1F) * scale + 1.0) / 2.0;
        }
        for (int i = 0; i < spheres.length - 1; i++) {
            double[] a = spheres[i];
            if (a[3] <= 0) continue;
            for (int j = i + 1; j < spheres.length; j++) {
                double[] b = spheres[j];
                if (b[3] <= 0) continue;
                double x = a[0]-b[0], y = a[1]-b[1], z = a[2]-b[2], r = a[3]-b[3];
                if (r*r > x*x + y*y + z*z) {
                    if (r > 0) b[3] = -1; else a[3] = -1;
                }
            }
        }
        BitSet seen = new BitSet(width * height * width);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (double[] s : spheres) {
            double r = s[3];
            if (r < 0) continue;
            int xmin = Math.max(x0, Mth.floor(s[0]-r)), xmax = Math.max(xmin, Mth.floor(s[0]+r));
            int ymin = Math.max(y0, Mth.floor(s[1]-r)), ymax = Math.max(ymin, Mth.floor(s[1]+r));
            int zmin = Math.max(z0, Mth.floor(s[2]-r)), zmax = Math.max(zmin, Mth.floor(s[2]+r));
            if (budget != null) budget.spend((xmax - xmin + 1) * (ymax - ymin + 1) * (zmax - zmin + 1));
            for (int x = xmin; x <= xmax; x++) {
                double nx = (x + 0.5 - s[0])/r;
                if (nx*nx >= 1) continue;
                for (int y = ymin; y <= ymax; y++) {
                    double ny = (y + 0.5 - s[1])/r, xy = nx*nx + ny*ny;
                    if (xy >= 1 || chunk.outsideY(y)) continue;
                    for (int z = zmin; z <= zmax; z++) {
                        double nz = (z + 0.5 - s[2])/r;
                        if (xy + nz*nz >= 1) continue;
                        int index = x - x0 + (y-y0)*width + (z-z0)*width*height;
                        if (seen.get(index)) continue;
                        seen.set(index);
                        offer(cursor.set(x,y,z), random, cfg);
                    }
                }
            }
        }
    }

    private boolean belowFloor(int x0, int z0, int width, int y0) {
        for (int x = Math.max(bounds.getMinBlockX(), x0); x <= Math.min(bounds.getMaxBlockX(), x0 + width); x++)
            for (int z = Math.max(bounds.getMinBlockZ(), z0); z <= Math.min(bounds.getMaxBlockZ(), z0 + width); z++)
                if (y0 <= chunk.floor(x,z)) return true;
        return false;
    }

    // MC ScatteredOreFeature.place + offsetTargetPos (no neighbor reads or native setBlock).
    void scattered(BlockPos origin, RandomSource random, Ore cfg) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int count = random.nextInt(cfg.size + 1);
        if (budget != null) budget.spend(count);
        for (int i = 0; i < count; i++) {
            int spread = Math.min(i, 7);
            cursor.setWithOffset(origin, offset(random, spread), offset(random, spread), offset(random, spread));
            offer(cursor, random, cfg);
        }
    }

    private static int offset(RandomSource random, int spread) {
        return Math.round((random.nextFloat() - random.nextFloat()) * spread);
    }
}
