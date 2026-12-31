package dk.trains.wagon.infrastructure.mixin;

import com.simibubi.create.api.contraption.storage.fluid.WrapperMountedFluidStorage;

import dk.trains.wagon.infrastructure.TankLimit;

import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = WrapperMountedFluidStorage.class, remap = false)
abstract class MountedTankMixin implements TankLimit {
    @Shadow @Final protected IFluidHandler wrapped;
    @Unique private boolean tsu$wagon;

    @Override
    public void tsu$setCapacity(int capacity) {
        if (wrapped instanceof FluidTank tank) {
            tsu$wagon = true;
            tank.setCapacity(capacity);
        }
    }

    @Inject(method = "fill", at = @At("HEAD"), cancellable = true, require = 1)
    private void tsu$preventOverflow(
            FluidStack fluid,
            IFluidHandler.FluidAction action,
            CallbackInfoReturnable<Integer> cir) {
        if (tsu$wagon && wrapped.getFluidInTank(0).getAmount() >= wrapped.getTankCapacity(0)) {
            cir.setReturnValue(0);
        }
    }
}
