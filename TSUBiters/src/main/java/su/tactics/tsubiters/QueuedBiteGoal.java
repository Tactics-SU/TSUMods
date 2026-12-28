package su.tactics.tsubiters;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.MainThreadRouteQueue.Cancel;
import su.tactics.tsubiters.MainThreadRouteQueue.Cause;
import su.tactics.tsubiters.MainThreadRouteQueue.State;
import su.tactics.tsubiters.MainThreadRouteQueue.Ticket;

/** Continuations for the two path-producing calls in 21.1.262 MeleeAttackGoal. */
final class QueuedBiteGoal extends Biter.BiteGoal {
    private final RouteProviders.Actor routes;
    private Ticket<Path> initial, replan;
    private long initialEpoch, runningEpoch, lastCheck;
    private Vec3 pathedTarget;
    private int replanDelay, attackDelay;

    QueuedBiteGoal(Biter mob, RouteProviders.Actor routes) {
        super(mob);
        this.routes = routes;
    }

    private boolean valid(LivingEntity target) {
        return target != null && target.isAlive() && !target.isRemoved() && target.level() == mob.level()
                && mob.getTarget() == target;
    }

    @Override public boolean canUse() {
        LivingEntity target = mob.getTarget();
        if (initial != null && (initialEpoch != routes.epoch() || !valid(target))) {
            routes.cancel(initial, Cancel.STALE);
            initial = null;
        }
        if (initial != null) {
            if (initial.state == State.READY || mob.isWithinMeleeAttackRange(target)) return true;
            if (initial.state != State.PENDING) initial = null;
            // No MOVE acquisition yet. Leave other goals and the active path alone. The pending
            // ticket resumes here on the next selector pass, not after a new 20-tick retry gate.
            return false;
        }
        long now = mob.level().getGameTime();
        if (now - lastCheck < 20) return false;
        lastCheck = now;
        if (!valid(target)) return false;
        if (mob.isWithinMeleeAttackRange(target)) return true;
        initialEpoch = routes.epoch();
        initial = routes.submit(Cause.BITE_START, target.getUUID(), () -> valid(target),
                () -> mob.getNavigation().createPath(target, 0));
        return false;
    }

    @Override public void start() {
        var ticket = initial;
        initial = null;
        runningEpoch = routes.epoch();
        if (ticket != null && ticket.state == State.READY && initialEpoch == runningEpoch && valid(mob.getTarget())) {
            mob.getNavigation().moveTo(ticket.result, SPEED);
        } else {
            // In melee reach already. Begin the same attack without treating pending as no path.
            routes.cancel(ticket, Cancel.STOP);
        }
        mob.setAggressive(true);
        replanDelay = attackDelay = 0;
    }

    @Override public void stop() {
        routes.cancel(initial, Cancel.STOP);
        routes.cancel(replan, Cancel.STOP);
        initial = replan = null;
        super.stop();
    }

    @Override public boolean canContinueToUse() { return valid(mob.getTarget()) && super.canContinueToUse(); }

    @Override public void tick() {
        LivingEntity target = mob.getTarget();
        if (!valid(target)) return;
        mob.getLookControl().setLookAt(target, 30F, 30F);
        if (runningEpoch != routes.epoch()) {
            routes.cancel(replan, Cancel.STALE);
            replan = null;
            runningEpoch = routes.epoch();
            replanDelay = 0;
            pathedTarget = null;
        }
        replanDelay = Math.max(0, replanDelay - 1);
        boolean completed = replan != null && replan.state != State.PENDING;
        if (completed) {
            // The real Entity-overload uses accuracy=1 and *does not* clear the path on null.
            if (replan.state == State.FAILED || replan.state == State.READY
                    && !mob.getNavigation().moveTo(replan.result, SPEED)) replanDelay += adjustedTickDelay(15);
            replan = null;
        }
        if (!completed && replan == null && replanDelay == 0 && (pathedTarget == null
                || target.distanceToSqr(pathedTarget) >= 1 || mob.getRandom().nextFloat() < 0.05F)) {
            pathedTarget = target.position();
            double distance = mob.distanceToSqr(target);
            replanDelay = adjustedTickDelay(4 + mob.getRandom().nextInt(7) + (distance > 1024 ? 10 : distance > 256 ? 5 : 0));
            replan = routes.submit(Cause.BITE_REPLAN, target.getUUID(), () -> valid(target),
                    () -> mob.getNavigation().createPath(target, 1));
        }
        attackDelay = Math.max(0, attackDelay - 1);
        checkAndPerformAttack(target); // Shared released wind-up, contact reach and LOS check.
    }

    @Override protected boolean isTimeToAttack() { return attackDelay == 0; }
    @Override protected void resetAttackCooldown() { attackDelay = getAttackInterval(); }
    @Override protected int getTicksUntilNextAttack() { return attackDelay; }
}
