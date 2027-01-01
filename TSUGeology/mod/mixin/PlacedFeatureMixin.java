package tsu.geology.mod.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tsu.geology.mod.FeatureGate;

@Mixin(PlacedFeature.class)
abstract class PlacedFeatureMixin {
    @Inject(method={"place","placeWithBiomeCheck"},at=@At("HEAD"),cancellable=true,require=2)
    private void tsugeology$filter(WorldGenLevel world,ChunkGenerator generator,RandomSource random,BlockPos pos,CallbackInfoReturnable<Boolean> result){
        if(FeatureGate.skip(world,(PlacedFeature)(Object)this,pos))result.setReturnValue(false);
    }
}
