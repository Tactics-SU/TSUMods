package su.tactics.tsupollution.observe.mixin;

import aztech.modern_industrialization.machines.blockentities.BoilerMachineBlockEntity;
import aztech.modern_industrialization.machines.blockentities.multiblocks.SteamBoilerMultiblockBlockEntity;
import aztech.modern_industrialization.machines.components.FuelBurningComponent;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsupollution.observe.Combustion;

@Mixin(value={BoilerMachineBlockEntity.class,SteamBoilerMultiblockBlockEntity.class},remap=false)
abstract class BoilerOwner {
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Laztech/modern_industrialization/machines/components/FuelBurningComponent;tick(Ljava/util/List;Ljava/util/List;Z)V"))
    private void tsup$owner(FuelBurningComponent component,List<?> items,List<?> fluids,boolean enabled,Operation<Void> original) {
        ScopedValue.where(Combustion.OWNER,(BlockEntity)(Object)this).run(()->original.call(component,items,fluids,enabled));
    }
}
