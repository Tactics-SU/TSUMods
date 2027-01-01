package su.tactics.tsufixes.mixin.malum;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Only Malum's initial half-resolution target. Lodestone resizes it at full resolution. */
@Pseudo
@Mixin(targets = "com.sammy.malum.client.renderer.renderpass.ParallelWorldRenderer", remap = false)
abstract class ParallelWorldRendererMixin {
    private static final String TARGET = "Lcom/mojang/blaze3d/pipeline/TextureTarget;<init>(IIZZ)V";

    @ModifyArg(method = "<init>()V", at = @At(value = "INVOKE", target = TARGET, ordinal = 0), index = 0, require = 0)
    private static int tsu$initialWidth(int width) { return Math.max(1, width); }

    @ModifyArg(method = "<init>()V", at = @At(value = "INVOKE", target = TARGET, ordinal = 0), index = 1, require = 0)
    private static int tsu$initialHeight(int height) { return Math.max(1, height); }
}
