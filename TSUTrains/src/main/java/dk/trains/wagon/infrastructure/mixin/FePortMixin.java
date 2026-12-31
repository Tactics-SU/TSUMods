package dk.trains.wagon.infrastructure.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mrh0.createaddition.blocks.portable_energy_interface.PortableEnergyInterfaceBlockEntity;
import com.mrh0.createaddition.blocks.portable_energy_interface.PortableEnergyInterfaceMovement;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;

import dk.trains.wagon.infrastructure.Battery;
import dk.trains.wagon.infrastructure.CargoRoute;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(
        targets =
                "com.mrh0.createaddition.blocks.portable_energy_interface.PortableEnergyInterfaceMovement",
        remap = false)
abstract class FePortMixin {
    @Inject(method = "tick", at = @At("HEAD"), require = 1)
    private void retract(MovementContext ctx, CallbackInfo ci) {
        if (ctx.motion.lengthSqr() > .0625
                && (ctx.world.isClientSide || ctx.data.contains("WorkingPos"))
                && Battery.ours(ctx)) {
            ((PortableEnergyInterfaceMovement) (Object) this).reset(ctx);
        }
    }

    @WrapOperation(
            method = {"findInterface", "tick"},
            require = 2,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/mrh0/createaddition/blocks/portable_energy_interface/"
                                        + "PortableEnergyInterfaceBlockEntity;startTransferringTo(Lcom/simibubi/"
                                        + "create/content/contraptions/Contraption;F)V"))
    private void connect(
            PortableEnergyInterfaceBlockEntity station,
            Contraption train,
            float distance,
            Operation<Void> start,
            MovementContext ctx) {
        ScopedValue.where(CargoRoute.CONNECTING, ctx)
                .run(() -> start.call(station, train, distance));
    }
}
