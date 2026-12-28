package su.tactics.tsubiters;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class AcidSpit extends ThrowableItemProjectile {
    private static final int LIFETIME = 35;

    public AcidSpit(EntityType<? extends AcidSpit> type, Level level) { super(type, level); }
    @Override protected Item getDefaultItem() { return Items.SLIME_BALL; }
    @Override protected double getDefaultGravity() { return 0.0; }

    @Override public void tick() {
        super.tick();
        if (isRemoved()) return;
        if (level().isClientSide) {
            level().addParticle(ParticleTypes.ITEM_SLIME, getX(), getY(), getZ(), 0, 0, 0);
        } else if (tickCount >= LIFETIME) {
            discard();
        }
    }

    @Override protected boolean canHitEntity(Entity entity) {
        return entity instanceof Player player && !player.isCreative() && super.canHitEntity(entity);
    }

    @Override protected void onHit(HitResult hit) {
        if (!(level() instanceof ServerLevel server)) return;
        if (hit instanceof EntityHitResult source) {
            source.getEntity().hurt(damageSources().mobProjectile(this, getOwner() instanceof Spitter s ? s : null), 5.0F);
        }
        // No vanilla block projectile callbacks, explosions, placed blocks or lingering area.
        Vec3 at = hit.getLocation();
        server.sendParticles(ParticleTypes.ITEM_SLIME, at.x, at.y, at.z, 7, 0.12, 0.12, 0.12, 0.12);
        discard();
    }
}
