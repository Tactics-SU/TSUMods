package su.tactics.tsuwrench.mixin;

import aztech.modern_industrialization.machines.MachineBlock;
import aztech.modern_industrialization.machines.MachineBlockEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsuwrench.mi.IndustrialPlacement;

@Mixin(value = MachineBlock.class, remap = false)
abstract class MiMachinePlacementMixin {
    @WrapOperation(method = "setPlacedBy", at = @At(value = "INVOKE", target =
            "Laztech/modern_industrialization/machines/MachineBlockEntity;onPlaced(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;)V"), require = 1, allow = 1)
    private void tsuwrench$packedOrientation(MachineBlockEntity be, LivingEntity placer, ItemStack stack,
                                             Operation<Void> original) {
        if (!IndustrialPlacement.preserveOrientation(be, stack)) {
            original.call(be, placer, stack);
            return;
        }
        // Hatches flip output after super.onPlaced; EI solar panels point output down there. Run the
        // whole native callback for ownership/etc. and restore only the directions already decoded.
        var facing = be.orientation.facingDirection;
        var output = be.orientation.outputDirection;
        original.call(be, placer, stack);
        be.orientation.facingDirection = facing;
        be.orientation.outputDirection = output;
        be.setChanged();
    }
}
