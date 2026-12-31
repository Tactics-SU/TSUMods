package dk.trains.wagon.infrastructure.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.tterrag.registrate.util.entry.BlockEntry;

import dk.trains.wagon.infrastructure.CabConsole;
import dk.trains.wagon.infrastructure.CargoRoute;

import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Create 6.0.10 checks the exact registry entry both when capturing a carriage
// and when discovering a conductor seat. Keep its orientation checks intact.
@Mixin(value = CarriageContraption.class, remap = false)
abstract class CarriageMixin {
    @Inject(method = "swapStorageAfterAssembly", at = @At("RETURN"), require = 1)
    private void tsu$refreshCapacity(CarriageContraptionEntity entity, CallbackInfo ci) {
        CargoRoute.refresh((CarriageContraption) (Object) this);
    }

    @WrapOperation(
            method = {"capture", "inControl"},
            require = 2,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lcom/tterrag/registrate/util/entry/BlockEntry;has(Lnet/minecraft/world/"
                                        + "level/block/state/BlockState;)Z"))
    private boolean tsu$recogniseConsole(
            BlockEntry<?> entry, BlockState state, Operation<Boolean> original) {
        return entry == AllBlocks.TRAIN_CONTROLS && state.getBlock() instanceof CabConsole
                || original.call(entry, state);
    }
}
