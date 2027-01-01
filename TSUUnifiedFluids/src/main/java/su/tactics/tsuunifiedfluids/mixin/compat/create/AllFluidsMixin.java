package su.tactics.tsuunifiedfluids.mixin.compat.create;

import java.lang.reflect.Method;
import java.util.function.Supplier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidInteractionRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsuunifiedfluids.core.Unifier;

/**
 * Create casts {@code AllFluids.HONEY.get()} to {@code BaseFlowingFluid.Flowing}. When create:honey is merged
 * into another mod's honey that cast fails, so the method is replaced: the honey/lava interaction is left to
 * the canonical honey's mod and only the chocolate one is kept. Reflection keeps Create out of the build.
 * Applied only when a rule merges create:honey (see TSUUnifiedFluidsMixinPlugin).
 */
@Mixin(targets = "com.simibubi.create.AllFluids", remap = false)
public abstract class AllFluidsMixin {
    @Inject(method = "registerFluidInteractions", at = @At("HEAD"), cancellable = true)
    private static void tsuunifiedfluids$registerFluidInteractions(CallbackInfo ci) {
        ci.cancel();
        try {
            Class<?> fluids = Class.forName("com.simibubi.create.AllFluids");
            Fluid chocolate = (Fluid) get(fluids.getField("CHOCOLATE").get(null));
            Class<?> stones = Class.forName("com.simibubi.create.content.decoration.palettes.AllPaletteStoneTypes");
            Object scoriaType = stones.getField("SCORIA").get(null);
            Object scoriaSupplier = stones.getMethod("getBaseBlock").invoke(scoriaType);
            FluidInteractionRegistry.addInteraction(NeoForgeMod.LAVA_TYPE.value(),
                    new FluidInteractionRegistry.InteractionInformation(chocolate.getFluidType(),
                            state -> state.isSource() ? Blocks.OBSIDIAN.defaultBlockState() : ((Block) get(scoriaSupplier)).defaultBlockState()));
        } catch (ReflectiveOperationException | RuntimeException e) {
            Unifier.LOG.error("Create compat: could not register the chocolate/lava interaction", e);
        }
    }

    private static Object get(Object supplier) {
        if (supplier instanceof Supplier<?> s) {
            return s.get();
        }
        try {
            Method m = supplier.getClass().getMethod("get");
            m.setAccessible(true);
            return m.invoke(supplier);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("not a supplier: " + supplier.getClass(), e);
        }
    }
}
