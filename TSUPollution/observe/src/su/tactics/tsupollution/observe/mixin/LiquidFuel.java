package su.tactics.tsupollution.observe.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsupollution.observe.CreateBurn;

@Mixin(targets="com.mrh0.createaddition.blocks.liquid_blaze_burner.LiquidBlazeBurnerBlockEntity",remap=false)
abstract class LiquidFuel {
    @ModifyExpressionValue(method="burningTick",at=@At(value="INVOKE",target="Lcom/mrh0/createaddition/recipe/liquid_burning/LiquidBurningRecipe;getBurnTime()I"))
    private int tsup$heat(int ticks,@Share("heat") LocalIntRef heat) {
        heat.set(ticks); return ticks;
    }
    @ModifyExpressionValue(method="burningTick",at=@At(value="INVOKE",target="Lnet/neoforged/neoforge/fluids/capability/templates/FluidTank;drain(ILnet/neoforged/neoforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/neoforged/neoforge/fluids/FluidStack;"))
    private FluidStack tsup$spent(FluidStack spent,@Share("heat") LocalIntRef heat) {
        CreateBurn.drain((BlockEntity)(Object)this,spent,heat.get());return spent;
    }
}
