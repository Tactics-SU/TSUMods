package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.Biter;
import su.tactics.tsubiters.HordeMarchChunks.Chunk;
import su.tactics.tsubiters.route.FlatGroupRoute;
import su.tactics.tsubiters.route.FlatGroupRoute.Cell;

/** A snapshot may guide a march but is never permission to move. Actual body sweeps use live FULL chunks. */
final class FlatTerrain {
    enum Check { OK, UNKNOWN, WINDOW, NOT_TICKING, HEIGHT, BLOCKED, BORDER, BUDGET, PATH_CHANGED }
    private final ServerLevel level;
    final WaveRules.Box bounds;
    final int y;
    private final boolean surface;
    private final char[][] columns;
    private final LocalSweep<LevelChunk, BlockState> sweep;

    FlatTerrain(ServerLevel level, WaveRules.Box bounds, int y) { this(level, bounds, y, false); }

    FlatTerrain(ServerLevel level, WaveRules.Box bounds, int y, boolean surface) {
        this.level = level;
        this.bounds = bounds;
        this.y = y;
        this.surface = surface;
        if (surface) {
            // These are coordinate limits, not a materialized survey. Each local search has its own budget.
            int axis = WaveRules.SURFACE_RANGE + 2 * WaveRules.SURFACE_PAD + 1;
            if (bounds.width() < 1 || bounds.depth() < 1 || bounds.width() > axis || bounds.depth() > axis)
                throw new IllegalArgumentException("surface corridor bounds");
            columns = null;
            sweep = null;
            return;
        }
        columns = new char[bounds.depth()][bounds.width()];
        for (char[] row : columns) java.util.Arrays.fill(row, '?');
        sweep = new LocalSweep<>(bounds, y, new LocalSweep.Access<>() {
            public LevelChunk full(int x, int z) { return level.getChunkSource().getChunkNow(x, z); }
            public boolean ticking(BlockPos p) { return level.isPositionEntityTicking(p); }
            public boolean insideBorder(BlockPos p) { return level.getWorldBorder().isWithinBounds(p); }
            public boolean insideSweepBorder(double minX, double minZ, double maxX, double maxZ) {
                var border = level.getWorldBorder();
                return minX >= border.getMinX() && minZ >= border.getMinZ()
                        && maxX <= border.getMaxX() && maxZ <= border.getMaxZ();
            }
            public BlockState state(LevelChunk chunk, BlockPos p) { return chunk.getBlockState(p); }
            public boolean support(BlockState b) { return FlatTerrain.support(b); }
            public boolean air(BlockState b) { return b.isAir(); }
            public String describe(BlockState b) {
                // StateHolder's suffix uses the native canonical Property#getName(value) spelling.
                String nativeState = b.toString();
                int properties = nativeState.indexOf('[');
                return BuiltInRegistries.BLOCK.getKey(b.getBlock()) + (properties < 0 ? "" : nativeState.substring(properties));
            }
        });
    }

    boolean isSurface() { return surface; }

    private SurfaceWorld surfaceView(Biter mob, Set<Chunk> allowed, boolean ticking) {
        return new SurfaceWorld(level, bounds, allowed, ticking, mob);
    }

    /** In surface mode this is a fresh diagnostic XZ projection, not a route graph. */
    FlatGroupRoute.Snapshot survey() {
        if ((long) bounds.width() * bounds.depth() > WaveRules.MAP_BUDGET)
            throw new IllegalArgumentException("survey exceeds local map budget");
        var live = surface ? surfaceView(null, null, false) : null;
        var rows = new ArrayList<String>(bounds.depth());
        var chunks = new HashMap<Long, LevelChunk>();
        var scratch = new BlockPos.MutableBlockPos();
        for (int j = 0; j < bounds.depth(); j++) {
            int z = bounds.z() + j;
            if (live != null) {
                var row = new StringBuilder(bounds.width());
                for (int i = 0; i < bounds.width(); i++) {
                    var sample = live.column(bounds.x() + i, z);
                    row.append(sample.check() == Check.UNKNOWN ? '?' : surfaceFeet(sample) ? '.' : '#');
                }
                rows.add(row.toString());
                continue;
            }
            for (int i = 0; i < bounds.width(); i++) {
                int x = bounds.x() + i;
                long key = ChunkPos.asLong(x >> 4, z >> 4);
                if (!chunks.containsKey(key)) chunks.put(key, level.getChunkSource().getChunkNow(x >> 4, z >> 4));
                LevelChunk c = chunks.get(key);
                if (c != null) columns[j][i] = sweep.floor(c, x, z, scratch, null) == Check.OK ? '.' : '#';
            }
            rows.add(new String(columns[j]));
        }
        return new FlatGroupRoute.Snapshot(bounds.x(), bounds.z(), rows);
    }

    SurfaceRoute.Result surfaceRoute(BlockPos start, BlockPos goal, int clearance, int visitLimit, int maxLeg) {
        if (!surface) throw new IllegalStateException("surface route on a flat adapter");
        return SurfaceRoute.search(surfaceView(null, null, false), bounds, start, goal, clearance, visitLimit, maxLeg);
    }

    private static boolean surfaceFeet(SurfaceSweep.Column col) {
        return col.check() == Check.OK && col.clear() >= SurfaceSweep.SMALL_HEIGHT;
    }

    Check seat(Cell cell) {
        if (surface) {
            var live = surfaceView(null, null, true);
            var col = live.column(cell.x(), cell.z());
            if (col.check() != Check.OK) return col.check();
            return surfaceSeat(live, new BlockPos(cell.x(), col.y(), cell.z()), 1, SurfaceSweep.SMALL_HEIGHT);
        }
        var p = at(cell);
        var chunk = level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
        if (chunk == null) return Check.UNKNOWN;
        if (!level.isPositionEntityTicking(p)) return Check.NOT_TICKING;
        return sweep.floor(chunk, p.getX(), p.getZ(), new BlockPos.MutableBlockPos(), null);
    }

    Check seat(BlockPos point) { return seat(point, 1, SurfaceSweep.SMALL_HEIGHT); }

    /** Check the intended feet XYZ, not whatever surface now lies above or below it. */
    Check seat(BlockPos point, double width, double height) {
        if (!surface) return point.getY() == y ? seat(cell(point)) : Check.HEIGHT;
        return surfaceSeat(surfaceView(null, null, true), point, width, height);
    }

    private static Check surfaceSeat(SurfaceWorld view, BlockPos point, double width, double height) {
        var col = view.column(point.getX(), point.getZ());
        if (col.check() != Check.OK) return col.check();
        if (col.y() != point.getY()) return Check.HEIGHT;
        var feet = Vec3.atBottomCenterOf(point);
        return SurfaceSweep.span(view, width / 2, height, feet, feet, null, -1, -1);
    }

    /** Fresh group/spawn projection. In surface mode null means no known standing height. */
    BlockPos at(Cell point) {
        if (!surface) return new BlockPos(point.x(), y, point.z());
        var col = surfaceView(null, null, false).column(point.x(), point.z());
        return surfaceFeet(col) ? new BlockPos(point.x(), col.y(), point.z()) : null;
    }

    static Cell cell(BlockPos pos) { return new Cell(pos.getX(), pos.getZ()); }

    Check arrival(Biter mob, Vec3 target, LocalSweep.Audit audit) {
        // Distance alone could mark an arrival on the wrong side of a wall. Demand a swept flat connection.
        var c = MarchWindow.chunk(mob.blockPosition());
        var nearby = new java.util.HashSet<Chunk>();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) nearby.add(new Chunk(c.x() + dx, c.z() + dz));
        return arrival(mob, target, nearby, audit);
    }

    /** Prefer the actual allowed window when the controller has one at the confirmation boundary. */
    Check arrival(Biter mob, Vec3 target, Set<Chunk> allowed, LocalSweep.Audit audit) {
        if (surface) {
            Vec3 from = mob.position();
            // A legal one-block link is permission to attempt movement, not an actual arrival.
            if (!mob.onGround() || Math.abs(from.y - target.y) > LocalSweep.CONTACT_EPS)
                return SurfaceSweep.refuse(audit, Check.HEIGHT, "SURFACE_ARRIVAL_REQUIRES_TARGET_HEIGHT", null);
            return surfaceSpan(mob, from, target, allowed, audit);
        }
        return sweep.arrival(mob.getBbWidth() / 2.0, mob.getBbHeight(), mob.position(), target, allowed, audit);
    }

    boolean connect(Biter mob, BlockPos target, Set<Chunk> allowed) {
        var feet = WaveBypassJoin.feet(target, mob.getBbWidth());
        if (surface) return surfaceSpan(mob, mob.position(), feet, allowed, null) == Check.OK;
        return sweep.arrival(mob.getBbWidth() / 2.0, mob.getBbHeight(), mob.position(), feet, allowed, null) == Check.OK;
    }

    Check stitch(Biter mob, Vec3 from, BlockPos to, Set<Chunk> allowed) {
        if (surface) return surfaceSpan(mob, from, WaveBypassJoin.feet(to, mob.getBbWidth()), allowed, null);
        return sweep.arrival(mob.getBbWidth() / 2.0, mob.getBbHeight(), from,
                WaveBypassJoin.feet(to, mob.getBbWidth()), allowed, null);
    }

    private Check surfaceSpan(Biter mob, Vec3 from, Vec3 to, Set<Chunk> allowed, LocalSweep.Audit audit) {
        return SurfaceSweep.span(surfaceView(mob, allowed, true), mob.getBbWidth() / 2.0, mob.getBbHeight(),
                from, to, audit, -1, -1);
    }

    LocalSweep.Plan remaining(Biter mob, Path path, Set<Chunk> allowed, boolean moving, LocalSweep.Audit audit) {
        if (surface) {
            var plan = SurfaceSweep.remaining(surfaceView(mob, allowed, true), mob.getBbWidth() / 2.0, mob.getBbHeight(),
                    mob.position(), path.getNextNodeIndex(), path.getNodeCount(), i -> path.getEntityPosAtNode(mob, i), moving, audit);
            if (moving && plan.check() == Check.OK && path.getEntityPosAtNode(mob, plan.targetIndex()).y > mob.getY() + LocalSweep.CONTACT_EPS
                    && mob.maxUpStep() < 1)
                return LocalSweep.Plan.refuse(SurfaceSweep.refuse(audit, Check.HEIGHT, "SURFACE_STEP_HEIGHT_UNAVAILABLE", null));
            return plan;
        }
        return sweep.remaining(mob.getBbWidth() / 2.0, mob.getBbHeight(), mob.position(), path.getNextNodeIndex(), path.getNodeCount(),
                i -> path.getEntityPosAtNode(mob, i), allowed, moving, audit);
    }

    static boolean support(BlockState b) {
        return b.is(Blocks.STONE) || b.is(Blocks.DIRT) || b.is(Blocks.GRASS_BLOCK) || b.is(Blocks.BEDROCK)
                || b.is(Blocks.SMOOTH_STONE) || b.is(Blocks.COBBLESTONE);
    }
}
