package su.tactics.tsupollution.observe.mixin;

import aztech.modern_industrialization.inventory.ConfigurableFluidStack;
import aztech.modern_industrialization.machines.components.FuelBurningComponent;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsupollution.api.PollutionAPI.Kind;
import su.tactics.tsupollution.observe.Combustion;

@Mixin(value=FuelBurningComponent.class,remap=false)
abstract class BoilerFuel {
    @ModifyExpressionValue(method="tick",at=@At(value="INVOKE",ordinal=1,target="Laztech/modern_industrialization/util/ItemStackHelper;consumeFuel(Laztech/modern_industrialization/inventory/ConfigurableItemStack;Z)Z"))
    private boolean tsup$item(boolean ok,@Local ItemStack stack) {
        if(ok && Combustion.OWNER.isBound())Combustion.boiler(Combustion.OWNER.get(),Kind.ITEM,
                BuiltInRegistries.ITEM.getKey(stack.getItem()),1,stack.getBurnTime(null));
        return ok;
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Laztech/modern_industrialization/inventory/ConfigurableFluidStack;decrement(J)V"))
    private void tsup$fluid(ConfigurableFluidStack tank,long amount,Operation<Void> original) {
        var fluid=tank.getResource().getFluid();
        original.call(tank,amount);
        if(Combustion.OWNER.isBound())Combustion.boiler(Combustion.OWNER.get(),Kind.FLUID,
                BuiltInRegistries.FLUID.getKey(fluid),amount,aztech.modern_industrialization.api.datamaps.FluidFuel.getEu(fluid)/20.0);
    }
}
