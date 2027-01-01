package su.tactics.tsupollution.observe.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsupollution.observe.client.Terrain;

@Mixin(BiomeColors.class)
abstract class BiomeTint {
    @ModifyReturnValue(method="getAverageColor",at=@At("RETURN"))
    private static int tsupollution$tint(int rgb,BlockAndTintGetter view,BlockPos pos,ColorResolver resolver){
        return Terrain.tint(rgb,pos,resolver==BiomeColors.WATER_COLOR_RESOLVER);
    }
}
