package su.tactics.tsurails;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.phys.Vec3;
import static su.tactics.tsurails.Route.Heading;

/** Extra traction only, on a directed route already admitted by the traffic guard. */
final class RailThrust {
    private RailThrust() {}
    private static final double STEP = .06, START = .02;

    static boolean powered(ServerLevel level, BlockPos pos, AbstractMinecart cart) {
        return cart.canUseRail() && cart.shouldDoRailFunctions() && RailPower.hasTractionPower(level,pos);
    }

    // The chord unit vector of vanilla's selected rail shape, oriented in the direction of travel.
    static Vec3 tangent(Heading in, Heading out) {
        var a = RouteRail.dir(in); var b = RouteRail.dir(out);
        return new Vec3(a.getStepX() + b.getStepX(), 0, a.getStepZ() + b.getStepZ()).normalize();
    }

    static void start(ServerLevel level, BlockPos pos, AbstractMinecart cart, Vec3 forward) {
        if (cart.getDeltaMovement().horizontalDistanceSqr() < 1.e-7 && powered(level,pos,cart)) {
            cart.setDeltaMovement(forward.scale(Math.min(START,cart.getMaxSpeedWithRail())));
        }
    }

    static void pass(ServerLevel level, BlockPos pos, AbstractMinecart cart, Vec3 forward) {
        if (!powered(level,pos,cart)) return;
        Vec3 v = cart.getDeltaMovement();
        double speed = v.horizontalDistance();
        double add = Math.min(STEP,cart.getMaxSpeedWithRail() - speed);
        if (add > 0 && speed > .01 && v.dot(forward) > 0) {
            cart.setDeltaMovement(v.add(v.x / speed * add,0,v.z / speed * add));
        }
    }
}
