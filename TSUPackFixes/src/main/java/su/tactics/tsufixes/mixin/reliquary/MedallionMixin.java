package su.tactics.tsufixes.mixin.reliquary;

import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import reliquary.item.HeroMedallionItem;

@Pseudo
@Mixin(targets = "reliquary.item.util.fluid.FluidHandlerHeroMedallion", remap = false)
public abstract class MedallionMixin {
    @Shadow public abstract ItemStack getContainer();
    @Shadow protected abstract int getMedallionXp();
    @Shadow protected abstract boolean isXpJuiceFluid(FluidStack fluid);
    @Unique private static final int TSU_MB = 20;
    @Unique private static final int TSU_MAX_XP = Integer.MAX_VALUE / TSU_MB;

    // Saturate only the fluid view. XP gained outside this capability can exceed it.
    @Redirect(method = "getFluidInTank", at = @At(value = "INVOKE",
            target = "Lreliquary/util/XpHelper;experienceToLiquid(I)I"), allow = 1)
    private int tsu$visible(int xp) {
        return Math.clamp(xp, 0, TSU_MAX_XP) * TSU_MB;
    }

    @Inject(method = "fill", at = @At("HEAD"), cancellable = true, allow = 1)
    private void tsu$fill(FluidStack fluid, FluidAction action, CallbackInfoReturnable<Integer> result) {
        int xp = getMedallionXp();
        int points = xp < 0 || xp >= TSU_MAX_XP || !isXpJuiceFluid(fluid) ? 0
                : Math.min(TSU_MAX_XP - xp, fluid.getAmount() / TSU_MB);
        if (points > 0 && action.execute()) tsu$store(xp + points);
        result.setReturnValue(Math.max(0, points) * TSU_MB);
    }

    // drain(int, action) delegates here, selecting Reliquary's own XP fluid.
    @Inject(method = "drain(Lnet/neoforged/neoforge/fluids/FluidStack;Lnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;",
            at = @At("HEAD"), cancellable = true, allow = 1)
    private void tsu$drain(FluidStack fluid, FluidAction action, CallbackInfoReturnable<FluidStack> result) {
        int xp = getMedallionXp();
        int points = isXpJuiceFluid(fluid) ? Math.min(xp, fluid.getAmount() / TSU_MB) : 0;
        if (points > 0 && action.execute()) tsu$store(xp - points);
        result.setReturnValue(points > 0 ? new FluidStack(fluid.getFluid(), points * TSU_MB) : FluidStack.EMPTY);
    }

    @Unique private void tsu$store(int xp) {
        ItemStack stack = getContainer();
        ((HeroMedallionItem) stack.getItem()).setExperience(stack, xp);
    }
}
