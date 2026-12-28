package su.tactics.tsubiters.waves;

import java.util.HashMap;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.HordeMarchChunks.Chunk;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;
import static su.tactics.tsubiters.waves.SurfaceSweep.Column;

/** A short-lived server-thread read view. Shape callbacks receive this guard, never a Level. */
final class SurfaceWorld implements SurfaceSweep.Access, CollisionGetter {
    // A canopy is not the floor. Low branches still fail headroom and the live body sweep.
    private static final Heightmap.Types TOP = Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
    private final ServerLevel level;
    private final WaveRules.Box bounds;
    private final Set<Chunk> allowed; // null for observation or spawn (no movement permit)
    private final boolean ticking;
    private final Entity entity;
    private final boolean march;
    private final SurfaceCache survey;
    private final HashMap<Long, LevelChunk> chunks = new HashMap<>();
    private final HashMap<Long, Column> columns = new HashMap<>();

    SurfaceWorld(ServerLevel level, WaveRules.Box bounds, Set<Chunk> allowed, boolean ticking, Entity entity) {
        this(level, bounds, allowed, ticking, entity, false);
    }

    SurfaceWorld(ServerLevel level, WaveRules.Box bounds, Set<Chunk> allowed, boolean ticking, Entity entity, boolean march) {
        this.march = march;
        if (!level.getServer().isSameThread()) throw new IllegalStateException("surface view outside server thread");
        this.level = level;
        this.bounds = bounds;
        this.allowed = allowed;
        this.ticking = ticking;
        this.entity = entity;
        survey = !ticking && entity == null && allowed == null && !march ? Waves.surveyCache(level) : null;
    }

    private static final class Refusal extends RuntimeException {
        final Check check;
        Refusal(Check check) { super(null, null, false, false); this.check = check; }
    }

    private LevelChunk full(int x, int z) {
        long key = ((long) z << 32) | Integer.toUnsignedLong(x);
        LevelChunk chunk = chunks.get(key);
        if (chunk != null) return chunk;
        if (allowed != null && !allowed.contains(new Chunk(x, z))) throw new Refusal(Check.WINDOW);
        chunk = level.getChunkSource().getChunkNow(x, z);
        if (chunk == null || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)) throw new Refusal(Check.UNKNOWN);
        // Entity ticking is a chunk property, independent of the height of the observation.
        if (ticking && !level.isPositionEntityTicking(new BlockPos(x << 4, getMinBuildHeight(), z << 4)))
            throw new Refusal(Check.NOT_TICKING);
        chunks.put(key, chunk);
        return chunk;
    }

    @Override public Column column(int x, int z) {
        long key = ((long) z << 32) | Integer.toUnsignedLong(x);
        return columns.computeIfAbsent(key, k -> readColumn(x, z));
    }

    @Override public Check step(BlockPos from, BlockPos to, double half, double height) {
        return survey == null ? direct(from,to,half,height) : survey.step(this,from,to,half,height);
    }

    private Column readColumn(int x, int z) {
        if (!bounds.contains(x, z) || !getWorldBorder().isWithinBounds(new BlockPos(x, 0, z)))
            return Column.refuse(Check.BORDER);
        try {
            LevelChunk chunk = full(x >> 4, z >> 4);
            // getHeight would prime a missing map by scanning the chunk; this adapter only reads a primed FULL map.
            if (!chunk.hasPrimedHeightmap(TOP)) return Column.refuse(Check.UNKNOWN);
            int y = chunk.getHeight(TOP, x, z) + 1;
            if (y <= getMinBuildHeight() || y >= getMaxBuildHeight()) return Column.refuse(Check.HEIGHT);
            if (survey != null && y + SurfaceSweep.HEADROOM < getMaxBuildHeight()) {
                // Ground + possible leaf step + four layers. Context-sensitive shapes
                // and block entities must never reuse a previous observation.
                var states = new BlockState[SurfaceSweep.HEADROOM + 2];
                var cursor = new BlockPos.MutableBlockPos();
                for (int i=0; i<states.length; i++) {
                    var state = chunk.getBlockState(cursor.set(x,y-1+i,z));
                    if (state.hasBlockEntity() || state.getBlock().hasDynamicShape() || state.is(Blocks.MOVING_PISTON))
                        return classify(x,y,z);
                    states[i] = state;
                }
                return survey.read(x,z,y,states,() -> classify(x,y,z));
            }
            return classify(x,y,z);
        } catch (Refusal e) {
            return Column.refuse(e.check);
        }
    }

    private Column classify(int x,int y,int z) {
        try {
            var p = new BlockPos.MutableBlockPos();
            BlockState ground = getBlockState(p.set(x, y - 1, z));
            if (unsafe(ground) || ground.hasBlockEntity() || ground.is(BlockTags.LOGS) || ground.is(BlockTags.LEAVES)
                    || !Block.isShapeFullBlock(ground.getCollisionShape(this, p))) return Column.refuse(Check.BLOCKED);
            // A single full leaf block lying directly on solid ground is a physical
            // step, not an overhead canopy. Never search upward through a tree.
            if (y + 1 < getMaxBuildHeight()) {
                var cover = getBlockState(p.set(x, y, z));
                if (leafFloor(cover,p)) {
                    y++;
                    // A marcher already pushed onto a thicker ground cover needs the
                    // actual support under its feet. Do not route the group into a crown.
                    if (march && entity.onGround() && entity.getY() == y+1 && y+1 < getMaxBuildHeight()
                            && leafFloor(getBlockState(p.set(x,y,z)),p)) y++;
                }
            }
            int clear = 0;
            while (clear < SurfaceSweep.HEADROOM && y + clear < getMaxBuildHeight()) {
                BlockState state = getBlockState(p.set(x, y + clear, z));
                if (unsafe(state) || state.hasBlockEntity() || !state.getCollisionShape(this, p).isEmpty()) break;
                clear++;
            }
            return new Column(Check.OK, y, clear);
        } catch (Refusal e) {
            return Column.refuse(e.check);
        }
    }

    private boolean leafFloor(BlockState state, BlockPos p) {
        return state.is(BlockTags.LEAVES) && !unsafe(state) && !state.hasBlockEntity()
                && Block.isShapeFullBlock(state.getCollisionShape(this,p));
    }

    private static boolean unsafe(BlockState s) {
        return !s.getFluidState().isEmpty() || s.is(BlockTags.FIRE) || s.is(Blocks.MAGMA_BLOCK)
                || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.CACTUS) || s.is(Blocks.SWEET_BERRY_BUSH)
                || s.is(Blocks.WITHER_ROSE) || s.is(Blocks.COBWEB) || s.is(Blocks.POINTED_DRIPSTONE)
                || s.is(Blocks.NETHER_PORTAL) || s.is(Blocks.END_PORTAL) || s.is(Blocks.END_GATEWAY);
    }

    @Override public boolean border(double minX, double minZ, double maxX, double maxZ) {
        var border = getWorldBorder();
        return minX >= border.getMinX() && minZ >= border.getMinZ() && maxX <= border.getMaxX() && maxZ <= border.getMaxZ();
    }

    @Override public Check body(double half, double base, double top, Vec3 a, Vec3 b) {
        // Group observations are a guide, without the per-entity collision context and readiness.
        if (!ticking) return Check.OK;
        var box = new AABB(Math.min(a.x, b.x) - half, base, Math.min(a.z, b.z) - half,
                Math.max(a.x, b.x) + half, top, Math.max(a.z, b.z) + half);
        try {
            // Use native shapes including protruding neighbors, but narrow their broad-phase hits
            // to the swept segment. The collision iterator's neighboring chunks go through full().
            for (var shape : getBlockCollisions(entity, box)) for (var obstacle : shape.toAabbs())
                if (SurfaceSweep.intersects(half, base, top, a, b, obstacle)) return Check.BLOCKED;
            return Check.OK;
        } catch (Refusal e) {
            return e.check;
        }
    }

    @Override public Check edgeBody(double half, double base, double top, Vec3 a, Vec3 b) {
        return edgeBody(half, base, top, a, b, true);
    }

    /** A correction is stricter than a walk. No skipping a trigger, liquid, obstacle,
     * missing floor or occupied space anywhere along the straight grounded link. */
    Check correction(double half,double height,Vec3 from,Vec3 to) {
        Check clear=SwarmRecovery.clear(this,half,height,from,to);
        if (clear!=Check.OK) return clear;
        try {
            var p=new BlockPos.MutableBlockPos();
            for(int x=(int)Math.floor(Math.min(from.x,to.x)-half);x<Math.ceil(Math.max(from.x,to.x)+half);x++)
                for(int z=(int)Math.floor(Math.min(from.z,to.z)-half);z<Math.ceil(Math.max(from.z,to.z)+half);z++) {
                    var ground=getBlockState(p.set(x,(int)from.y-1,z));
                    if (ground.hasBlockEntity() || unsafe(ground) || !ground.isCollisionShapeFullBlock(this,p)) return Check.BLOCKED;
                    for(int y=(int)from.y;y<Math.ceil(from.y+height);y++)
                        if (!getBlockState(p.set(x,y,z)).isAir()) return Check.BLOCKED;
                }
            return Check.OK;
        } catch (Refusal e) { return e.check; }
    }

    @Override public Check marchBody(double half, double base, double top, Vec3 a, Vec3 b) {
        // As in ordinary Flow, the swarm is not terrain. Only DEPLOY needs a vacant seat.
        return edgeBody(half, base, top, a, b, false);
    }

    private Check edgeBody(double half, double base, double top, Vec3 a, Vec3 b, boolean vacant) {
        if (!ticking || allowed == null || entity == null) return Check.WINDOW;
        Check clear = body(half, base, top, a, b);
        if (clear != Check.OK) return clear;
        var box = new AABB(Math.min(a.x, b.x) - half, base, Math.min(a.z, b.z) - half,
                Math.max(a.x, b.x) + half, top, Math.max(a.z, b.z) + half);
        try {
            // Lower columns need not report headroom all the way up to the shelf. Check
            // non-colliding hazards (fluids, fire, etc.) at the actual swept body height.
            var p = new BlockPos.MutableBlockPos();
            for (int z = (int) Math.floor(box.minZ); z < (int) Math.ceil(box.maxZ); z++)
                for (int x = (int) Math.floor(box.minX); x < (int) Math.ceil(box.maxX); x++)
                    for (int y = (int) Math.floor(base); y < (int) Math.ceil(top); y++) {
                        if (!SurfaceSweep.intersects(half, base, top, a, b, new AABB(x, y, z, x + 1, y + 1, z + 1))) continue;
                        var state = getBlockState(p.set(x, y, z));
                        if (unsafe(state) || state.hasBlockEntity()) return Check.BLOCKED;
                    }
            if (!vacant) return Check.OK;
            for (var other : level.getEntities(entity, box, e -> e.isPushable() || e.canBeCollidedWith()))
                if (SurfaceSweep.intersects(half, base, top, a, b, other.getBoundingBox())) return Check.BLOCKED;
            return Check.OK;
        } catch (Refusal e) {
            return e.check;
        }
    }

    @Override public BlockGetter getChunkForCollisions(int x, int z) { full(x, z); return this; }
    @Override public BlockState getBlockState(BlockPos p) {
        BlockState s = full(p.getX() >> 4, p.getZ() >> 4).getBlockState(p);
        // Moving collision can depend on a block entity and extend beyond its own cell.
        if (s.is(Blocks.MOVING_PISTON)) throw new Refusal(Check.BLOCKED);
        return s;
    }
    @Override public net.minecraft.world.level.material.FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
    @Override public BlockEntity getBlockEntity(BlockPos p) { throw new Refusal(Check.BLOCKED); }
    @Override public int getHeight() { return level.getHeight(); }
    @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    @Override public net.minecraft.world.level.border.WorldBorder getWorldBorder() { return level.getWorldBorder(); }
    @Override public java.util.List<net.minecraft.world.phys.shapes.VoxelShape> getEntityCollisions(Entity e, AABB box) {
        // This is a terrain proof. Physical entity collisions remain Minecraft's responsibility.
        throw new Refusal(Check.BLOCKED);
    }
}
