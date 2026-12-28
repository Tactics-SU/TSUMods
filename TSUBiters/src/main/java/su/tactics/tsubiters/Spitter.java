package su.tactics.tsubiters;

import java.util.EnumSet;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class Spitter extends Monster {
    public static final int RELEASE_TICK = 16;
    public static final int POSE_END_TICK = 26;
    private static final int CYCLE_TICKS = 50;
    private static final double RANGE_SQR = 12.0 * 12.0;
    // Timestamp rather than a local client timer: late trackers see the current phase too.
    private static final EntityDataAccessor<Long> SPIT_START =
            SynchedEntityData.defineId(Spitter.class, EntityDataSerializers.LONG);
    private final SpitterTier tier;
    private long nextAttack;

    public Spitter(EntityType<? extends Spitter> type, Level level, SpitterTier tier) {
        super(type, level);
        this.tier = tier;
        xpReward = 5;
    }

    public static AttributeSupplier.Builder attributes() {
        return createMonsterAttributes().add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.26).add(Attributes.FOLLOW_RANGE, 24.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SPIT_START, -1L);
    }

    public float spitPhase(float partialTick) {
        long start = entityData.get(SPIT_START);
        return start < 0 ? -1.0F : level().getGameTime() - start + partialTick;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(2, new SpitGoal());
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.75));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 7.0F));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    private boolean canShoot(LivingEntity target) {
        return distanceToSqr(target) <= RANGE_SQR && getSensing().hasLineOfSight(target);
    }

    private void fire(LivingEntity target) {
        if (!(level() instanceof ServerLevel server)) return;
        float yaw = yBodyRot * Mth.DEG_TO_RAD;
        Vec3 aim = new Vec3(target.getX(), target.getY(0.52), target.getZ());
        // Sampled at setPose(1) from the authored BIG spit-pose mouth. At contact do
        // not spawn beyond the target. Ray-check the extrusion from the body as well.
        Vec3 center = position().add(0, 1.1944 * tier.scale(), 0);
        double forward = Math.max(0, Math.min(1.3941 * tier.scale(),
                Math.sqrt(horizontalDistanceSqr(aim)) - 0.45));
        Vec3 mouth = center.add(-Mth.sin(yaw) * forward, 0, Mth.cos(yaw) * forward);
        if (server.clip(new ClipContext(center, mouth, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, this)).getType() != HitResult.Type.MISS) return;
        AcidSpit shot = new AcidSpit(TSUBiters.acidType(), server);
        shot.setOwner(this);
        shot.setPos(mouth);
        Vec3 dir = aim.subtract(mouth);
        shot.shoot(dir.x, dir.y, dir.z, 0.72F, 0.0F);
        server.addFreshEntity(shot);
    }

    private double horizontalDistanceSqr(Vec3 other) {
        double dx = other.x - getX(), dz = other.z - getZ();
        return dx * dx + dz * dz;
    }

    private final class SpitGoal extends Goal {
        private LivingEntity target;
        private long nextPath;

        private SpitGoal() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }

        @Override public boolean canUse() {
            return getTarget() instanceof Player player && eligible(player);
        }
        @Override public void start() { target = getTarget(); nextPath = 0; }
        @Override public boolean canContinueToUse() {
            return target == getTarget() && target instanceof Player player && eligible(player);
        }
        private boolean eligible(Player player) {
            return player.isAlive() && !player.isCreative() && !player.isSpectator();
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void stop() {
            entityData.set(SPIT_START, -1L);
            getNavigation().stop();
            target = null;
        }
        @Override public void tick() {
            long now = level().getGameTime();
            getLookControl().setLookAt(target, 35.0F, 30.0F);
            long start = entityData.get(SPIT_START);
            if (start >= 0) {
                getNavigation().stop();
                // The authored head is part of the continuous body chain. Turn the
                // whole creature with its aim instead of leaving the mouth sideways.
                setYBodyRot(getYHeadRot());
                if (now == start + RELEASE_TICK && canShoot(target)) fire(target);
                if (now >= start + POSE_END_TICK) entityData.set(SPIT_START, -1L);
            } else if (canShoot(target)) {
                getNavigation().stop();
                if (now >= nextAttack) {
                    entityData.set(SPIT_START, now);
                    nextAttack = now + CYCLE_TICKS;
                }
            } else if (now >= nextPath) {
                nextPath = now + 10;
                getNavigation().moveTo(target, 1.1);
            }
        }
    }
}
