package dk.trains.wagon.infrastructure.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.contraptions.Contraption;

import dk.trains.wagon.infrastructure.Battery;

import net.neoforged.neoforge.energy.IEnergyStorage;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(
        targets =
                "com.mrh0.createaddition.blocks.portable_energy_interface.PortableEnergyInterfaceBlockEntity",
        remap = false)
abstract class FeStationMixin {
    @WrapOperation(
            method = "startTransferringTo",
            require = 1,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/mrh0/createaddition/blocks/portable_energy_interface/"
                                        + "PortableEnergyManager;get(Lcom/simibubi/create/content/contraptions/"
                                        + "Contraption;)Lnet/neoforged/neoforge/energy/IEnergyStorage;"))
    private IEnergyStorage select(Contraption train, Operation<IEnergyStorage> original) {
        return Battery.route(train, () -> original.call(train));
    }
}
