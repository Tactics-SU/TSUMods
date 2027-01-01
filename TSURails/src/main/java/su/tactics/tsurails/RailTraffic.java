package su.tactics.tsurails;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Physical guard independent of MineColonies; applies only on approach to our blocks. */
public final class RailTraffic {
    private RailTraffic(){}
    private record Hold(BlockPos from,Route.Heading heading,double speed){}
    private static final java.util.Map<AbstractMinecart,Hold> undecided=new java.util.WeakHashMap<>();
    static BlockPos railAt(ServerLevel w,AbstractMinecart c){var p=c.blockPosition();return w.getBlockState(p.below()).getBlock() instanceof BaseRailBlock?p.below():p;}
    public static void tick(EntityTickEvent.Pre e){
        if(!(e.getEntity() instanceof AbstractMinecart c)||!(c.level() instanceof ServerLevel w))return;
        var p=railAt(w,c);Interlocking.leaveGate(w,c,p);var here=w.getBlockState(p);if(!(here.getBlock() instanceof BaseRailBlock)){Interlocking.stopAtSignal(w,c,p,here);return;}
        Vec3 v=c.getDeltaMovement();
        if(here.getBlock() instanceof Signal && (v.horizontalDistanceSqr()<1.e-7 || OneWay.allows(here,RouteRail.dir(RouteRail.heading(v.x,v.z)))) && Interlocking.stopAtSignal(w,c,p,here)){e.setCanceled(true);return;}
        if(!(here.getBlock() instanceof Signal))Interlocking.stopAtSignal(w,c,p,here);
        v=c.getDeltaMovement(); Hold hold=undecided.get(c);
        if(hold!=null){var target=p.relative(RouteRail.dir(hold.heading));if(hold.from.equals(p)&&w.getBlockState(target).getBlock() instanceof RouteRail){
            if(!RouteRail.canApproach(w,target,c,hold.heading)){c.setDeltaMovement(Vec3.ZERO);e.setCanceled(true);return;}
            var d=RouteRail.dir(hold.heading);v=new Vec3(d.getStepX()*hold.speed,0,d.getStepZ()*hold.speed);c.setDeltaMovement(v);
        }undecided.remove(c);}
        if(here.getBlock() instanceof RouteRail rail && rail.boosted){
            // Use the committed chord, not heading(v) (ambiguous on a 45-degree curve).
            if(!rail.prepareBoost(w,p,c)){c.setDeltaMovement(Vec3.ZERO);e.setCanceled(true);}
            return;
        }
        if(v.horizontalDistanceSqr()<1.e-7)return;
        Direction d=RouteRail.dir(RouteRail.heading(v.x,v.z));var next=p.relative(d);var target=w.getBlockState(next);
        if(target.getBlock() instanceof RouteRail && !(here.getBlock() instanceof RouteRail) && !RouteRail.canApproach(w,next,c,Route.Heading.valueOf(d.name()))){undecided.put(c,new Hold(p,Route.Heading.valueOf(d.name()),Math.min(.4,Math.max(.06,v.horizontalDistance()))));c.setDeltaMovement(Vec3.ZERO);e.setCanceled(true);return;}
        if(!OneWay.allows(here,d) || !OneWay.allows(target,d) && !(here.getBlock() instanceof RouteRail)){
            c.setDeltaMovement(0,v.y,0);e.setCanceled(true);
        }
    }
}
