package su.tactics.tsubiters;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class NestItem extends Item {
    private static final int[][] SUPPORT = {{0,0},{3,0},{-3,0},{0,3},{0,-3},{2,2},{-2,2},{2,-2},{-2,-2}};
    private final boolean spitter;

    NestItem(boolean spitter) {
        super(new Properties());
        this.spitter = spitter;
    }

    @Override public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        if (context.getClickedFace() != Direction.UP || player == null || player.isSpectator()) return InteractionResult.PASS;
        var level = context.getLevel();
        BlockPos cell = context.getClickedPos().above();
        if (!level.mayInteract(player, cell) || !player.mayUseItemAt(cell, Direction.UP, context.getItemInHand())) {
            return InteractionResult.FAIL;
        }
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel server)) return InteractionResult.FAIL;

        Vec3 center = Vec3.atBottomCenterOf(cell);
        AABB volume = Nest.ENVELOPE.move(center);
        if (level.isOutsideBuildHeight(BlockPos.containing(volume.minX, volume.minY - 1, volume.minZ))
                || level.isOutsideBuildHeight(BlockPos.containing(volume.maxX, volume.maxY, volume.maxZ))
                || !level.hasChunksAt(BlockPos.containing(volume.minX, volume.minY, volume.minZ),
                        BlockPos.containing(volume.maxX, volume.maxY, volume.maxZ))
                || !level.getWorldBorder().isWithinBounds(volume)
                || level.getBlockCollisions(null, volume).iterator().hasNext()
                || level.containsAnyLiquid(volume)) return InteractionResult.FAIL;
        for (int[] pad : SUPPORT) {
            BlockPos floor = cell.offset(pad[0], -1, pad[1]);
            BlockState ground = level.getBlockState(floor);
            if (!ground.isFaceSturdy(level, floor, Direction.UP)) return InteractionResult.FAIL;
        }
        if (!level.getEntitiesOfClass(Nest.class, volume.inflate(5, 4.1, 5),
                other -> other.isAlive() && other.getBoundingBoxForCulling().intersects(volume)).isEmpty()) {
            return InteractionResult.FAIL;
        }
        Nest nest = TSUBiters.nestType(spitter).create(server);
        if (nest == null) return InteractionResult.FAIL;
        nest.setPos(center);
        for (var part : nest.getParts()) {
            if (!level.getEntitiesOfClass(LivingEntity.class, part.getBoundingBox(),
                    EntitySelector.NO_SPECTATORS.and(e -> e.isAlive())).isEmpty()) return InteractionResult.FAIL;
        }
        if (!server.addFreshEntity(nest)) return InteractionResult.FAIL;
        context.getItemInHand().consume(1, player);
        server.playSound(null, cell, SoundEvents.SLIME_BLOCK_PLACE, SoundSource.BLOCKS, 1, .8F);
        return InteractionResult.CONSUME;
    }
}
