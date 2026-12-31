package dk.trains.wagon.infrastructure.mixin;

import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceRenderer;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;

import dk.trains.wagon.infrastructure.Trains;
import dk.trains.wagon.infrastructure.client.PortModels;

import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Both the regular renderer and Flywheel ask these selectors for each moving piece.
@Mixin(value = PortableStorageInterfaceRenderer.class, remap = false)
abstract class PortRendererMixin {
    @Inject(method = "getTopForState", at = @At("HEAD"), cancellable = true, require = 1)
    private static void tsu$head(BlockState state, CallbackInfoReturnable<PartialModel> result) {
        if (state.is(Trains.FLUID_PORT.get())) {
            result.setReturnValue(PortModels.FLUID_HEAD);
        } else if (state.is(Trains.CARGO_PORT.get())) {
            result.setReturnValue(PortModels.HEAD);
        }
    }

    @Inject(method = "getMiddleForState", at = @At("HEAD"), cancellable = true, require = 1)
    private static void tsu$sleeve(
            BlockState state, boolean active, CallbackInfoReturnable<PartialModel> result) {
        if (state.is(Trains.CARGO_PORT.get()) || state.is(Trains.FLUID_PORT.get())) {
            result.setReturnValue(active ? PortModels.ACTIVE : PortModels.SLEEVE);
        }
    }
}
