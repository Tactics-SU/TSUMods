package su.tactics.tsupollution.observe.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsupollution.observe.CreateBurn;

@Mixin(targets="dev.simulated_team.simulated.content.blocks.portable_engine.PortableEngineBlockEntity",remap=false)
abstract class PortableFuel {
    @Shadow private int burnTime;
    @Shadow public abstract boolean isCurrentFuelInfinite();

    // Mutually exclusive commits. ContainerSlot.shrink replaces the stack with a copy;
    // tick's local therefore still identifies the spent item, even for the last unit.
    @Inject(method="tick",require=2,allow=2,at={
        @At(value="INVOKE",shift=At.Shift.AFTER,target="Ldev/simulated_team/simulated/multiloader/inventory/ContainerSlot;shrink(J)V"),
        @At(value="INVOKE",shift=At.Shift.AFTER,target="Ldev/simulated_team/simulated/multiloader/inventory/ContainerSlot;setStack(Lnet/minecraft/world/item/ItemStack;)V")})
    private void tsup$portable(CallbackInfo ci,@Local ItemStack fuel) {
        CreateBurn.portable((BlockEntity)(Object)this,fuel,burnTime,isCurrentFuelInfinite());
    }
}
