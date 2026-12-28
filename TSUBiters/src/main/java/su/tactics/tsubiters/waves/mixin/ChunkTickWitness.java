package su.tactics.tsubiters.waves.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsubiters.waves.Waves;

@Mixin(ServerLevel.class)
abstract class ChunkTickWitness {
    @Inject(method = "tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V", at = @At("HEAD"), remap = false, require = 1, allow = 1)
    private void tsubiters$waveChunkTick(LevelChunk chunk, int randomTickSpeed, CallbackInfo callback) {
        Waves.blockChunkTick((ServerLevel) (Object) this, chunk.getPos());
    }
}
