package dk.trains.wagon.infrastructure.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceBlockEntity;
import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceMovement;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.trains.entity.CarriageContraption;

import dk.trains.wagon.infrastructure.CargoRoute;
import dk.trains.wagon.infrastructure.Trains;

import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PortableStorageInterfaceMovement.class, remap = false)
abstract class CargoPortMixin {
    // Create skips its station lookup above 0.25 blocks/tick. A fast departure
    // can skip reset entirely, leaving the animation chasing the docked position.
    @Inject(method = "tick", at = @At("HEAD"), require = 1)
    private void tsu$retractOnDeparture(MovementContext ctx, CallbackInfo ci) {
        if (!(ctx.state.is(Trains.CARGO_PORT.get()) || ctx.state.is(Trains.FLUID_PORT.get()))) {
            return;
        }
        if (ctx.contraption instanceof CarriageContraption
                && ctx.motion.lengthSqr() > .25 * .25
                && (ctx.world.isClientSide || ctx.data.contains("WorkingPos"))) {
            ((PortableStorageInterfaceMovement) (Object) this).reset(ctx);
        }
    }

    @WrapOperation(
            method = {"findInterface", "tick"},
            require = 2,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/contraptions/actors/psi/"
                                        + "PortableStorageInterfaceBlockEntity;startTransferringTo(Lcom/simibubi/"
                                        + "create/content/contraptions/Contraption;F)V"))
    private void tsu$connect(
            PortableStorageInterfaceBlockEntity station,
            Contraption train,
            float distance,
            Operation<Void> start,
            MovementContext ctx) {
        if (ctx.state.is(Trains.FLUID_PORT.get()) || ctx.state.is(Trains.CARGO_PORT.get())) {
            ScopedValue.where(CargoRoute.CONNECTING, ctx)
                    .run(() -> start.call(station, train, distance));
        } else {
            start.call(station, train, distance);
        }
    }

    // Normalize only the moving end for Create's exact block identity check.
    @ModifyVariable(
            method = "getStationaryInterfaceAt",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0,
            require = 1)
    private BlockState tsu$stationInterface(BlockState moving) {
        if (moving.is(Trains.FLUID_PORT.get())) {
            return AllBlocks.PORTABLE_FLUID_INTERFACE
                    .getDefaultState()
                    .setValue(DirectionalBlock.FACING, moving.getValue(DirectionalBlock.FACING));
        }
        return moving.is(Trains.CARGO_PORT.get())
                ? AllBlocks.PORTABLE_STORAGE_INTERFACE
                        .getDefaultState()
                        .setValue(DirectionalBlock.FACING, moving.getValue(DirectionalBlock.FACING))
                : moving;
    }
}
