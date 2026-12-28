package su.tactics.tsubiters.breach.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import su.tactics.tsubiters.breach.StructureTracking;

@Mixin(value = LevelChunk.class, remap = false)
public abstract class StructureChunkMixin implements StructureTracking.ChunkHook {
    @Inject(method = "setBlockState", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(III"
                    + "Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"), require = 1)
    private void tsubiters$changing(BlockPos pos, BlockState next, boolean moving,
                                    CallbackInfoReturnable<BlockState> callback) {
        StructureTracking.beforeWrite((LevelChunk) (Object) this, pos, next);
    }
}
