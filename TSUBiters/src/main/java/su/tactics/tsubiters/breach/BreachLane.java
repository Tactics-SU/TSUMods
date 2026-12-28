package su.tactics.tsubiters.breach;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** A conservative proof that one transverse layer opens a real flat lane for this body. */
final class BreachLane {
    private static final double EPS = 1e-5;
    static final double MAX_LENGTH = 12;
    private static final double REACH = .85;
    private static final Direction[] FACES = Direction.values();

    record Obstacle(BlockPos pos, BlockState state, float hardness, Vec3 aim) {}

    private BreachLane() {}

    static boolean nearObstacle(ServerLevel level, PathfinderMob mob, BlockPos goal) {
        double dx = goal.getX() + .5 - mob.getX(), dz = goal.getZ() + .5 - mob.getZ();
        AABB body = mob.getBoundingBox().deflate(EPS);
        AABB front = Math.abs(dx) >= Math.abs(dz) ? body.inflate(0, 0, 1).expandTowards(Math.copySign(REACH, dx), 0, 0)
                : body.inflate(1, 0, 0).expandTowards(0, 0, Math.copySign(REACH, dz));
        return loaded(level, Mth.floor(front.minX) - 1, Mth.floor(front.minZ) - 1,
                Mth.floor(front.maxX) + 1, Mth.floor(front.maxZ) + 1)
                && level.getBlockCollisions(mob, front).iterator().hasNext();
    }

    static Obstacle inspect(ServerLevel level, PathfinderMob mob, BlockPos goal) {
        final int y = goal.getY();
        final double x = mob.getX(), z = mob.getZ();
        final double dx = goal.getX() + .5 - x, dz = goal.getZ() + .5 - z;
        final boolean alongX = Math.abs(dx) >= Math.abs(dz);
        if (Math.abs(alongX ? dz : dx) > .5 * Math.abs(alongX ? dx : dz)) return null;
        AABB body = mob.getBoundingBox();
        double half = Math.max(body.getXsize(), body.getZsize()) * .5;
        if (half > 1.25 || body.getYsize() > 2.5) return null;
        // WalkNodeEvaluator reserves floor(width+1) columns, not just the physical AABB.
        // In particular a 1.0-wide SMALL can physically fit where vanilla cannot walk.
        int columns = Mth.floor(mob.getBbWidth() + 1);
        double padX = alongX ? half : half + 1, padZ = alongX ? half + 1 : half;
        int minX = Mth.floor(Math.min(x, x + dx) - padX + EPS), maxX = Mth.floor(Math.max(x, x + dx) + padX - EPS);
        int minZ = Mth.floor(Math.min(z, z + dz) - padZ + EPS), maxZ = Mth.floor(Math.max(z, z + dz) + padZ - EPS);
        double origin = alongX ? x : z, axis = alongX ? dx : dz, end = origin + axis;
        int top = Mth.floor(body.maxY - EPS);
        if (!loaded(level, minX - 1, minZ - 1, maxX + 1, maxZ + 1)) return null;

        Integer plane = null;
        Obstacle first = null;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int i = minX; i <= maxX; ++i) for (int j = minZ; j <= maxZ; ++j) {
            int p = alongX ? i : j;
            double t = Mth.clamp((p + .5 - origin) / axis, 0, 1);
            double cross = alongX ? z + t * dz : x + t * dx;
            if (!BreachPolicy.sweeps(x, z, dx, dz, half, i, j)
                    && !BreachPolicy.navigationStrip(cross, columns, alongX ? j : i)) continue;
            cursor.set(i, y - 1, j);
            if (!level.getWorldBorder().isWithinBounds(cursor) || !solid(level, cursor, level.getBlockState(cursor))) return null;
            for (int k = y; k <= top; ++k) {
                cursor.set(i, k, j);
                BlockState state = level.getBlockState(cursor);
                if (!state.getFluidState().isEmpty()) return null;
                if (state.getCollisionShape(level, cursor).isEmpty()) continue;
                // A partially opened lane can overlap the front of the current hitbox along
                // this axis. Never select a block inside the body or a wall containing the goal.
                if (plane != null && plane != p || (axis > 0 ? origin >= p + 1 - EPS || end - half < p + 1 - EPS
                        : origin <= p + EPS || end + half > p + EPS)) return null;
                plane = p;
                if (!safe(level, cursor, state)) return null;
                BlockPos pos = cursor.immutable();
                Vec3 aim = hit(level, mob, pos);
                if (aim != null && (first == null || k < first.pos().getY()
                        || k == first.pos().getY() && aim.distanceToSqr(mob.position()) < first.aim().distanceToSqr(mob.position()))) {
                    first = new Obstacle(pos, state, state.getDestroySpeed(level, pos), aim);
                }
            }
        }
        return first;
    }

    static BlockState stateIfLoaded(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null || level.isOutsideBuildHeight(pos) ? null : chunk.getBlockState(pos);
    }

    private static boolean loaded(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        for (int cx = minX >> 4; cx <= maxX >> 4; ++cx) for (int cz = minZ >> 4; cz <= maxZ >> 4; ++cz) {
            if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
        }
        return true;
    }

    static boolean safe(ServerLevel level, BlockPos pos, BlockState state) {
        if (!level.getWorldBorder().isWithinBounds(pos) || !solid(level, pos, state)
                || !Structures.eligible(level, pos)) return false;
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0 || !Float.isFinite(hardness)) return false;
        for (Direction side : FACES) {
            BlockPos neighbor = pos.relative(side);
            BlockState adjacent = stateIfLoaded(level, neighbor);
            if (adjacent == null) return false;
            if (side == Direction.DOWN) {
                // The floor can be natural; no need to identify it as a structure. A now-open
                // cell below an upper row is fine, since only stable blocks can be selected.
                if (!adjacent.isAir() && !solid(level, neighbor, adjacent)) return false;
            } else if (!adjacent.isAir()
                    && (!solid(level, neighbor, adjacent) || !Structures.eligible(level, neighbor))) {
                // Do not strip supports from attached items, falling blocks, cables, BEs or
                // unknown neighboring data. A stable adjacent building cube is harmless.
                return false;
            }
        }
        return true;
    }

    private static boolean solid(ServerLevel level, BlockPos pos, BlockState state) {
        return !state.hasBlockEntity() && !(state.getBlock() instanceof FallingBlock)
                && state.getFluidState().isEmpty() && state.isCollisionShapeFullBlock(level, pos);
    }

    static Vec3 hit(ServerLevel level, PathfinderMob mob, BlockPos pos) {
        if (!inReach(mob.getBoundingBox(), pos)) return null;
        Vec3 eye = mob.getEyePosition();
        Vec3 aim = Vec3.atCenterOf(pos);
        if (!loaded(level, Mth.floor(Math.min(eye.x, aim.x)), Mth.floor(Math.min(eye.z, aim.z)),
                Mth.floor(Math.max(eye.x, aim.x)), Mth.floor(Math.max(eye.z, aim.z)))) return null;
        BlockHitResult clip = level.clip(new ClipContext(eye, aim, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob));
        return clip.getType() == BlockHitResult.Type.BLOCK && clip.getBlockPos().equals(pos) ? aim : null;
    }

    static boolean inReach(AABB body, BlockPos pos) {
        double x = gap(body.minX, body.maxX, pos.getX());
        double y = gap(body.minY, body.maxY, pos.getY());
        double z = gap(body.minZ, body.maxZ, pos.getZ());
        return x + z <= REACH && x * x + y * y + z * z <= REACH * REACH
                && !(body.maxX > pos.getX() + EPS && body.minX < pos.getX() + 1 - EPS
                && body.maxZ > pos.getZ() + EPS && body.minZ < pos.getZ() + 1 - EPS);
    }

    private static double gap(double min, double max, int cell) {
        return Math.max(0, Math.max(min - cell - 1, cell - max));
    }
}
