package su.tactics.tsubiters;

import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

final class NestSpawning {
    private static final int PERIOD = 100;
    private static final int LOCAL_LIMIT = 4;
    private static final int[][] EDGE = {{6,0},{5,5},{0,6},{-5,5},{-6,0},{-5,-5},{0,-6},{5,-5}};
    private static final int[] HEIGHTS = {0, -1, 1};

    private NestSpawning() {}

    static void tick(ServerLevel server, Nest nest) {
        BlockPos pos = nest.blockPosition();
        if (server.getDifficulty() == Difficulty.PEACEFUL
                || Math.floorMod(server.getGameTime() + pos.hashCode(), PERIOD) != 0
                || server.getNearestPlayer(nest.getX(), nest.getY() + .5, nest.getZ(), 18,
                        e -> e.isAlive() && !e.isSpectator()) == null) return;

        AABB population = new AABB(pos).inflate(10, 5, 10);
        // Observe an already entity-loaded neighborhood; never request a missing chunk.
        for (int x = SectionPos.blockToSectionCoord(Mth.floor(population.minX));
                x <= SectionPos.blockToSectionCoord(Mth.floor(population.maxX)); x++) {
            for (int z = SectionPos.blockToSectionCoord(Mth.floor(population.minZ));
                    z <= SectionPos.blockToSectionCoord(Mth.floor(population.maxZ)); z++) {
                if (server.getChunkSource().getChunkNow(x, z) == null || !server.areEntitiesLoaded(ChunkPos.asLong(x, z))) return;
            }
        }
        boolean spitters = nest.isSpitter();
        var nearby = new ArrayList<Mob>(LOCAL_LIMIT);
        if (spitters) {
            server.getEntities(EntityTypeTest.forClass(Spitter.class), population, Mob::isAlive, nearby, LOCAL_LIMIT);
        } else {
            server.getEntities(EntityTypeTest.forClass(Biter.class), population, Mob::isAlive, nearby, LOCAL_LIMIT);
        }
        if (nearby.size() >= LOCAL_LIMIT) return;

        EntityType<? extends Mob> type = spitters ? TSUBiters.type(SpitterTier.SMALL) : TSUBiters.type(BiterTier.SMALL);
        AABB footprint = Nest.ENVELOPE.move(nest.position());
        int first = server.random.nextInt(EDGE.length);
        for (int i = 0; i < EDGE.length; i++) {
            int[] edge = EDGE[(i + first) % EDGE.length];
            for (int dy : HEIGHTS) {
                BlockPos spot = pos.offset(edge[0], dy, edge[1]);
                if (trySpawn(server, type, spot, edge, footprint)) return;
            }
        }
    }

    private static boolean trySpawn(ServerLevel level, EntityType<? extends Mob> type, BlockPos spot, int[] edge, AABB footprint) {
        if (!level.isPositionEntityTicking(spot) || level.isOutsideBuildHeight(spot.below()) || level.isOutsideBuildHeight(spot.above())) return false;
        if (!level.getBlockState(spot.below()).isFaceSturdy(level, spot.below(), Direction.UP)) return false;
        double x = spot.getX() + 0.5, y = spot.getY(), z = spot.getZ() + 0.5;
        AABB box = type.getSpawnAABB(x, y, z);
        if (box.maxX > footprint.minX && box.minX < footprint.maxX
                && box.maxZ > footprint.minZ && box.minZ < footprint.maxZ) return false;
        if (!level.getWorldBorder().isWithinBounds(box) || !level.noCollision(box) || level.containsAnyLiquid(box)) return false;
        var occupants = new ArrayList<LivingEntity>(1);
        level.getEntities(EntityTypeTest.forClass(LivingEntity.class), box,
                EntitySelector.NO_SPECTATORS.and(e -> e.isAlive()), occupants, 1);
        if (!occupants.isEmpty()) return false;
        Mob mob = type.create(level);
        if (mob == null) return false;
        float out = (float) Math.toDegrees(Math.atan2(-edge[0], edge[1]));
        mob.moveTo(x, y, z, out, 0);
        mob.setYBodyRot(out);
        mob.setYHeadRot(out);
        return level.addFreshEntity(mob);
    }
}
