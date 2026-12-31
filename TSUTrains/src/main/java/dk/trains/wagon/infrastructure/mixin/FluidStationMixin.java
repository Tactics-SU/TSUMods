package dk.trains.wagon.infrastructure.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.api.contraption.storage.fluid.MountedFluidStorageWrapper;
import com.simibubi.create.content.contraptions.actors.psi.PortableFluidInterfaceBlockEntity;

import dk.trains.wagon.infrastructure.CargoRoute;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = PortableFluidInterfaceBlockEntity.class, remap = false)
abstract class FluidStationMixin {
    @ModifyExpressionValue(
            method = "startTransferringTo",
            require = 1,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/simibubi/create/content/contraptions/"
                                        + "MountedStorageManager;getFluids()Lcom/simibubi/create/api/contraption/"
                                        + "storage/fluid/MountedFluidStorageWrapper;"))
    private MountedFluidStorageWrapper tsu$selectTank(MountedFluidStorageWrapper all) {
        return CargoRoute.select(all);
    }
}
