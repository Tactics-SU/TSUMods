package dk.trains.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mrh0.createaddition.blocks.portable_energy_interface.*;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import dk.trains.CargoRoute;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@org.spongepowered.asm.mixin.Pseudo
@Mixin(targets="com.mrh0.createaddition.blocks.portable_energy_interface.PortableEnergyInterfaceMovement",remap=false)
abstract class FePortMixin {
    @org.spongepowered.asm.mixin.injection.Inject(method="tick",at=@At("HEAD"),require=1)
    private void retract(MovementContext ctx, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if(ctx.motion.lengthSqr()>.0625 && (ctx.world.isClientSide || ctx.data.contains("WorkingPos"))
                && dk.trains.Battery.ours(ctx))
            ((PortableEnergyInterfaceMovement)(Object)this).reset(ctx);
    }

    @WrapOperation(method={"findInterface","tick"},require=2,at=@At(value="INVOKE",
        target="Lcom/mrh0/createaddition/blocks/portable_energy_interface/PortableEnergyInterfaceBlockEntity;startTransferringTo(Lcom/simibubi/create/content/contraptions/Contraption;F)V"))
    private void connect(PortableEnergyInterfaceBlockEntity station, Contraption train, float distance,
                         Operation<Void> start, MovementContext ctx) {
        ScopedValue.where(CargoRoute.CONNECTING,ctx).run(() -> start.call(station,train,distance));
    }
}
