package lab.craftoria.roxycompat.mixin;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import lab.craftoria.roxycompat.client.ResidentMask;
import me.cortex.nvidium.Nvidium;
import me.cortex.nvidium.mixin.sodium.SodiumWorldRendererAccessor;
import me.cortex.nvidium.sodiumCompat.INvidiumWorldRendererGetter;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.rasanovum.roxyhost.RoxyChunkBoundaryMask;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RoxyChunkBoundaryMask.class, remap = false)
abstract class BoundaryMaskMixin {
    @Shadow @Final private LongOpenHashSet visible;
    @Shadow private void applyVisible(Object renderer) throws ReflectiveOperationException { throw new AssertionError(); }
    @Unique private boolean tsu$wasAcedium;
    @Unique private boolean tsu$warnedMissing;

    @Inject(method = "sync(Ljava/lang/Object;)V", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void tsu$fromAcedium(Object renderer, CallbackInfo ci) throws ReflectiveOperationException {
        if (!Nvidium.IS_ENABLED) {
            if (tsu$wasAcedium) LoggerFactory.getLogger("TSU Roxy Compat").info("Boundary mask returned to Sodium");
            tsu$wasAcedium = false;
            return;
        }

        if (!((Object) SodiumWorldRenderer.instanceNullable() instanceof SodiumWorldRendererAccessor access)) return;
        if (!((Object) access.getRenderSectionManager() instanceof INvidiumWorldRendererGetter getter)) return;
        var nvidiumRenderer = getter.getRenderer();
        if (nvidiumRenderer == null) return;
        if (!((Object) nvidiumRenderer.getSectionManager() instanceof ResidentSectionsAccess sections)) {
            if (!tsu$warnedMissing) LoggerFactory.getLogger("TSU Roxy Compat")
                    .warn("Acedium is active but resident boundary mask is unavailable; using Sodium fallback");
            tsu$warnedMissing = true;
            tsu$wasAcedium = false;
            return;
        }
        ResidentMask.fill(sections.tsu$resident(), sections.tsu$hidden(), visible);
        applyVisible(renderer);
        if (!tsu$wasAcedium) LoggerFactory.getLogger("TSU Roxy Compat")
                .info("Boundary mask using Acedium resident sections minus hidden ({} sections)", visible.size());
        tsu$wasAcedium = true;
        ci.cancel();
    }
}
