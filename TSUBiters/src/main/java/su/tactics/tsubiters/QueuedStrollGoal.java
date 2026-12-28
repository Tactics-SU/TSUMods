package su.tactics.tsubiters;

import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.MainThreadRouteQueue.Cancel;
import su.tactics.tsubiters.MainThreadRouteQueue.Cause;
import su.tactics.tsubiters.MainThreadRouteQueue.State;
import su.tactics.tsubiters.MainThreadRouteQueue.Ticket;

/** Keeps the vanilla random-position calculation and MOVE ownership while a path is pending. */
final class QueuedStrollGoal extends WaterAvoidingRandomStrollGoal {
    private final RouteProviders.Actor routes;
    private Ticket<Path> request;
    private long epoch;

    QueuedStrollGoal(Biter mob, RouteProviders.Actor routes) {
        super(mob, 0.75);
        this.routes = routes;
    }

    @Override public void start() {
        var wanted = new Vec3(wantedX, wantedY, wantedZ);
        epoch = routes.epoch();
        request = routes.submit(Cause.STROLL, wanted, () -> !mob.hasControllingPassenger(),
                () -> mob.getNavigation().createPath(wanted.x, wanted.y, wanted.z, 1));
    }

    @Override public boolean canContinueToUse() {
        if (mob.hasControllingPassenger()) return false;
        if (request != null) {
            if (epoch != routes.epoch()) {
                routes.cancel(request, Cancel.STALE);
            } else if (request.state == State.PENDING) {
                return true; // Pending keeps MOVE; it is not Navigation.isDone().
            } else if (request.state == State.READY || request.state == State.FAILED) {
                // In vanilla only the coordinate overload clears the old path on real failure.
                mob.getNavigation().moveTo(request.result, speedModifier);
            }
            request = null;
        }
        return super.canContinueToUse();
    }

    @Override public void stop() {
        routes.cancel(request, Cancel.STOP);
        request = null;
        super.stop();
    }
}
