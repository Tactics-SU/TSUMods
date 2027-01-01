package su.tactics.tsuunifiedfluids.mixin.compat.creatingspace;

import org.spongepowered.asm.mixin.Mixin;
import su.tactics.tsuunifiedfluids.compat.CreatingSpaceCompat;

/** Marker for the plugin's instruction-level preApply; the upstream initializer stays in place. */
@Mixin(targets = CreatingSpaceCompat.TARGET, remap = false)
public abstract class FluidInitMixin {}
