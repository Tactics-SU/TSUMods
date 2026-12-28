package su.tactics.tsubiters;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AnimationState;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import su.tactics.tsubiters.breach.BiterBreach;
import su.tactics.tsubiters.waves.MarchNavigation;
import su.tactics.tsubiters.waves.WaveArrival;
import su.tactics.tsubiters.waves.Waves;

public final class Biter extends Monster {
    // Private entity event; not a vanilla shared LivingEntity event.
    private static final byte BITE_START = -70;
    private static final int WINDUP_TICKS = 5;
    private int biteStartTick;
    // Initialized by registerGoals during Mob construction (server only).
    private RouteProviders.Actor queuedRoutes;
    // Runtime-only: arriving/unloading/restarting must never leave a saved mob in march AI.
    private boolean waveMarching;
    private boolean surfaceMarch;
    private boolean wavePaused;
    private boolean waveRaid;
    private Player raidTarget;
    private int raidWindup, raidAttackCooldown;
    private Goal biteGoal, strollGoal, lookAtPlayerGoal, randomLookGoal, playerTargetGoal, raidMoveGoal;
    private WaveArrival waveArrival;
    public final AnimationState biteAnimation = new AnimationState();

    public Biter(EntityType<? extends Biter> type, Level level) {
        super(type, level);
        xpReward = 5;
    }

    public static AttributeSupplier.Builder attributes() {
        return createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.30)
                .add(Attributes.ATTACK_DAMAGE, 4.0)
                .add(Attributes.FOLLOW_RANGE, 24.0);
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        return new MarchNavigation(this, level);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(-1, new MarchGoal(this));
        goalSelector.addGoal(0, new FloatGoal(this));
        if (RouteProviders.select(getType()) == RouteProviders.Mode.MAIN_THREAD_QUEUE) {
            queuedRoutes = new RouteProviders.Actor(this);
            biteGoal = new QueuedBiteGoal(this, queuedRoutes);
            strollGoal = new QueuedStrollGoal(this, queuedRoutes);
        } else {
            biteGoal = new BiteGoal(this);
            strollGoal = new WaterAvoidingRandomStrollGoal(this, 0.75);
        }
        lookAtPlayerGoal = new LookAtPlayerGoal(this, Player.class, 7.0F);
        randomLookGoal = new RandomLookAroundGoal(this);
        playerTargetGoal = new PlayerTargetGoal(this);
        addOrdinaryGoals();
    }

    private void addOrdinaryGoals() {
        goalSelector.addGoal(2, biteGoal);
        goalSelector.addGoal(5, strollGoal);
        goalSelector.addGoal(6, lookAtPlayerGoal);
        goalSelector.addGoal(7, randomLookGoal);
        targetSelector.addGoal(1, playerTargetGoal);
    }

    @Override
    public void handleEntityEvent(byte event) {
        if (event == BITE_START) {
            biteStartTick = tickCount;
            biteAnimation.start(tickCount);
        } else {
            super.handleEntityEvent(event);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide && biteAnimation.isStarted() && tickCount - biteStartTick >= 12) {
            biteAnimation.stop();
        }
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        float before = waveRaid ? getHealth() + getAbsorptionAmount() : 0;
        boolean hurt = super.hurt(source, amount);
        // Attribute a projectile to its player, never supply the shooter's coordinates.
        if (hurt && waveRaid && getHealth() + getAbsorptionAmount() < before
                && level() instanceof ServerLevel && source.getEntity() instanceof Player player) {
            Waves.raidDamage(this, player);
        }
        return hurt;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (waveMarching) return;
        if (waveRaid) {
            raidBite();
            return;
        }
        LivingEntity target = getTarget();
        if (target != null && target.isAlive() && !target.isRemoved() && target.level() == level()) {
            // Not a melee-goal continuation: a null or partial bite path cannot suppress breaching.
            BiterBreach.tick(this, target.blockPosition());
        }
    }

    RouteProviders.Actor queuedRoutes() { return queuedRoutes; }

    @Override protected void doPush(net.minecraft.world.entity.Entity other) {
        if (waveMarching && other instanceof Biter b && b.waveMarching && Waves.skipShallowPush(this,b)) return;
        super.doPush(other);
    }

    public boolean waveMarching() { return waveMarching; }
    public boolean wavePaused() { return wavePaused; }
    public void wavePause(boolean hold) { wavePaused = hold; }

    public boolean waveRaid() { return waveRaid; }

    // Called at the controller boundary, not from inside either GoalSelector.
    public void waveRaid(boolean enabled) {
        if (waveRaid == enabled) return;
        if (enabled) {
            if (!(getNavigation() instanceof MarchNavigation)) throw new IllegalStateException("raid requires march navigator");
            waveRaid = true;
            // Removing, not merely outranking, also stops currently running goals and queued requests.
            goalSelector.removeGoal(biteGoal);
            goalSelector.removeGoal(strollGoal);
            goalSelector.removeGoal(lookAtPlayerGoal);
            goalSelector.removeGoal(randomLookGoal);
            targetSelector.removeGoal(playerTargetGoal);
            if (queuedRoutes != null) queuedRoutes.targetChanged();
            BiterBreach.targetChanged(this);
            raidMoveGoal = new RaidMoveGoal(this);
            goalSelector.addGoal(-1, raidMoveGoal);
            getNavigation().stop();
        } else {
            if (getTarget() == null) clearRaidTarget();
            else setTarget(null); // The hook can veto clearing the vanilla slot, not the raid order.
            goalSelector.removeGoal(raidMoveGoal);
            raidMoveGoal = null;
            raidAttackCooldown = 0;
            waveRaid = false;
            addOrdinaryGoals();
        }
    }

    public Player waveRaidTarget() {
        return waveRaid && raidTarget == getTarget() && validRaidTarget(raidTarget) ? raidTarget : null;
    }

    public boolean waveRaidBiting() { return raidWindup > 0 && waveRaidTarget() != null; }

    /** Block-bite animation only; reach, wind-up and damage belong to the raid controller. */
    public void raidSwing(BlockPos target) {
        if (target == null || !waveRaid || !isAlive() || isRemoved()
                || getTarget() != null || !(level() instanceof ServerLevel)) return;
        getLookControl().setLookAt(target.getX() + 0.5, target.getY() + 0.5, target.getZ() + 0.5, 30F, 30F);
        level().broadcastEntityEvent(this, BITE_START);
    }

    // LOS was checked individually by RaidController; never look up or retest an alternate here.
    public boolean acceptRaidTarget(Player target) {
        if (!waveRaid || !(level() instanceof ServerLevel) || !isAlive() || isRemoved() || !validRaidTarget(target)) return false;
        // A previous hook replacement is not a fresh acceptance; a veto could leave it unchanged.
        if (getTarget() == target) return raidTarget == target;
        applyTarget(target);
        if (!waveRaid || getTarget() != target || !validRaidTarget(target)) return false;
        raidTarget = target;
        if (waveArrival != null) waveArrival = null;
        return true;
    }

    private boolean validRaidTarget(Player target) {
        return target != null && target.isAlive() && !target.isRemoved() && target.level() == level()
                && !target.isCreative() && !target.isSpectator() && canAttack(target) && !isAlliedTo(target);
    }

    private void clearRaidTarget() {
        raidTarget = null;
        raidWindup = 0;
        // A live march permit is not a raid path and belongs to the march controller.
        if (!waveMarching) getNavigation().stop();
    }

    private void raidBite() {
        if (raidAttackCooldown > 0) --raidAttackCooldown;
        Player target = waveRaidTarget();
        if (target == null) {
            if (raidTarget != null) clearRaidTarget();
            return;
        }
        if (raidWindup > 0) {
            if (--raidWindup == 0 && raidContact(target)) doHurtTarget(target);
        } else if ((raidAttackCooldown == 0 || !getNavigation().isDone()) && raidContact(target)) {
            getNavigation().stop();
            if (raidAttackCooldown == 0) {
                getLookControl().setLookAt(target, 30F, 30F);
                raidAttackCooldown = 20;
                raidWindup = WINDUP_TICKS;
                level().broadcastEntityEvent(this, BITE_START);
            }
        }
    }

    private boolean raidContact(Player target) {
        if (!isWithinMeleeAttackRange(target) || !(level() instanceof ServerLevel serverLevel)) return false;
        // The short eye ray can cross a diagonal chunk boundary even when both ends are loaded.
        // Include a block of padding for the ray traversal's endpoint nudge and adjacent shapes.
        int minX = SectionPos.blockToSectionCoord(Math.min(getX(), target.getX()) - 1);
        int maxX = SectionPos.blockToSectionCoord(Math.max(getX(), target.getX()) + 1);
        int minZ = SectionPos.blockToSectionCoord(Math.min(getZ(), target.getZ()) - 1);
        int maxZ = SectionPos.blockToSectionCoord(Math.max(getZ(), target.getZ()) + 1);
        var chunks = serverLevel.getChunkSource();
        for (int x = minX; x <= maxX; ++x) {
            for (int z = minZ; z <= maxZ; ++z) {
                var chunk = chunks.getChunkNow(x, z);
                if (chunk == null || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)) return false;
            }
        }
        return getSensing().hasLineOfSight(target);
    }

    @Override public float maxUpStep() {
        // Never persist a height attribute or grant an extra step to a released combat AI.
        return surfaceMarch ? 1.0F : super.maxUpStep();
    }

    public void waveMarch(boolean marching) { waveMarch(marching, false); }

    public void waveMarch(boolean marching, boolean surface) {
        if (waveMarching == marching) return;
        if (marching && !(getNavigation() instanceof MarchNavigation)) throw new IllegalStateException("march requires march navigator");
        waveMarching = marching;
        surfaceMarch = marching && surface;
        wavePaused = marching;
        getNavigation().stop();
        if (marching) setTarget(null);
    }

    public void beginWaveDeploy() {
        if (!waveMarching || !surfaceMarch) throw new IllegalStateException("deploy requires a surface march");
        surfaceMarch = false; // Deploy uses level links only, not the march's extra step height.
        wavePaused = true;
        getNavigation().stop();
    }

    @Override public void checkDespawn() {
        // Outside the march, keep vanilla/NeoForge checks, including peaceful and the despawn event.
        if (!waveMarching) super.checkDespawn();
    }

    @Override public boolean removeWhenFarAway(double distance) {
        if (waveArrival != null && isAlive() && !hasCustomName() && !hasLiveWaveTarget()
                && Waves.ownsArrival(this, waveArrival)) return false;
        return super.removeWhenFarAway(distance);
    }

    public WaveArrival waveArrival() { return waveArrival; }

    public void beginWaveArrival(WaveArrival arrival) {
        if (waveArrival == null && isAlive() && !hasCustomName() && !hasLiveWaveTarget()) waveArrival = arrival;
    }

    public void postWaveArrival(boolean owned, boolean groupInFlight) {
        if (waveArrival != null && (!isAlive() || hasCustomName()
                || !waveArrival.post(owned, groupInFlight, hasLiveWaveTarget()))) waveArrival = null;
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (waveArrival != null) waveArrival.save(tag);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        var saved = WaveArrival.read(tag, getUUID());
        waveArrival = !hasCustomName() ? saved : null;
    }

    private boolean hasLiveWaveTarget() {
        if (waveRaid) return waveRaidTarget() != null;
        var target = getTarget();
        return target != null && target != this && target.isAlive() && !target.isRemoved() && target.level() == level();
    }

    @Override
    public void setTarget(LivingEntity target) {
        if (waveRaid) {
            if (target != null) return; // Only acceptRaidTarget may introduce a threat.
            clearRaidTarget();
        } else if (waveMarching && target != null) return;
        applyTarget(target);
    }

    private void applyTarget(LivingEntity target) {
        LivingEntity previous = getTarget();
        super.setTarget(target);
        // A replacement may be live, but does not count as a personally observed raid target.
        if (!waveRaid && waveArrival != null && hasLiveWaveTarget()) waveArrival = null;
        if (previous != getTarget()) {
            if (waveRaid) clearRaidTarget();
            if (queuedRoutes != null) queuedRoutes.targetChanged();
            BiterBreach.targetChanged(this);
        }
    }

    private static final class MarchGoal extends Goal {
        private final Biter biter;
        MarchGoal(Biter biter) {
            this.biter = biter;
            setFlags(java.util.EnumSet.of(Flag.MOVE, Flag.JUMP));
        }
        @Override public boolean canUse() { return biter.waveMarching; }
        @Override public boolean canContinueToUse() { return canUse(); }
    }

    private static final class RaidMoveGoal extends Goal {
        private final Biter biter;
        RaidMoveGoal(Biter biter) {
            this.biter = biter;
            setFlags(java.util.EnumSet.of(Flag.MOVE));
        }
        @Override public boolean canUse() { return biter.waveRaid && !biter.waveMarching; }
        @Override public boolean canContinueToUse() { return canUse(); }
    }

    private static final class PlayerTargetGoal extends NearestAttackableTargetGoal<Player> {
        private final Biter biter;

        PlayerTargetGoal(Biter biter) {
            super(biter, Player.class, true);
            this.biter = biter;
        }

        @Override public boolean canUse() { return !biter.waveMarching && !biter.waveRaid && super.canUse(); }

        @Override
        public boolean canContinueToUse() {
            if (biter.waveMarching || biter.waveRaid) return false;
            // LOS is expected to be blocked during the work. Preserve every other vanilla
            // continuation gate, and restore vanilla memory immediately when the work stops.
            int ordinaryMemory = unseenMemoryTicks;
            if (BiterBreach.holdingTarget(biter, biter.getTarget())) unseenMemoryTicks = 20_000;
            try {
                return super.canContinueToUse();
            } finally {
                unseenMemoryTicks = ordinaryMemory;
            }
        }
    }

    static class BiteGoal extends MeleeAttackGoal {
        static final double SPEED = 1.18;
        private int windup;

        BiteGoal(Biter biter) {
            // Stay in the attack goal when navigation is stopped for a bite.
            super(biter, SPEED, true);
        }

        @Override
        public void stop() {
            windup = 0;
            super.stop();
        }

        @Override
        protected void checkAndPerformAttack(LivingEntity target) {
            boolean inReach = target.isAlive() && mob.isWithinMeleeAttackRange(target)
                    && mob.getSensing().hasLineOfSight(target);
            if (windup > 0 || inReach) mob.getNavigation().stop();
            if (windup > 0) {
                // The target can evade during the wind-up. Check reach and sight again on contact.
                if (--windup == 0 && inReach) mob.doHurtTarget(target);
            } else if (inReach && isTimeToAttack()) {
                resetAttackCooldown();
                windup = WINDUP_TICKS;
                mob.level().broadcastEntityEvent(mob, BITE_START);
            }
        }
    }
}
