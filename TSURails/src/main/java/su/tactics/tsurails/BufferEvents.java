package su.tactics.tsurails;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Register on NeoForge.EVENT_BUS. Pre-tick braking supplements physical collision. */
public final class BufferEvents {
    public static void onEntityTick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof AbstractMinecart cart) || cart.level().isClientSide) return;
        Vec3 v=cart.getDeltaMovement();
        if(v.horizontalDistanceSqr()<1e-8) return;
        BlockPos origin=cart.blockPosition();
        for(Direction dir: Direction.Plane.HORIZONTAL) {
            BlockPos pos=origin.relative(dir);
            BlockState state=cart.level().getBlockState(pos);
            if (!(state.getBlock() instanceof BufferStopBlock)) continue;
            Direction facing=state.getValue(BufferStopBlock.FACING);
            if(facing!=dir.getOpposite()) continue;
            double distance=(pos.getX()+0.5-cart.getX())*dir.getStepX()+(pos.getZ()+0.5-cart.getZ())*dir.getStepZ();
            double speed=v.x*dir.getStepX()+v.z*dir.getStepZ();
            if(speed>0 && distance<=0.5+cart.getBbWidth()/2+speed+0.03) BufferStopBlock.brake(cart,facing);
        }
    }
}
