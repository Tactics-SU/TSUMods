package dk.trains.wagon.infrastructure.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import dk.trains.wagon.infrastructure.client.MovingLights;

import net.minecraft.world.level.lighting.BlockLightEngine;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockLightEngine.class)
abstract class TrainLightMixin {
    @ModifyReturnValue(method = "getEmission", at = @At("RETURN"), require = 1)
    private int tsu$carriageLight(int original, long pos) {
        return MovingLights.emission(this, pos, original);
    }
}
