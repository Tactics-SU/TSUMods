package su.tactics.tsupollution.observe.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsupollution.observe.CreateBurn;

@Mixin(targets="com.mrh0.createaddition.blocks.liquid_blaze_burner.LiquidBlazeBurnerBlock",remap=false)
abstract class LiquidItem {
    // First shrink merely empties a fluid container into storage.
    @WrapOperation(method="tryInsert",at=@At(value="INVOKE",ordinal=1,target="Lnet/minecraft/world/item/ItemStack;shrink(I)V"))
    private static void tsup$solid(ItemStack stack,int count,Operation<Void> original,
            @Local(argsOnly=true) Level level,@Local(argsOnly=true) BlockPos pos,
            @Local(argsOnly=true,ordinal=2) boolean simulate) {
        CreateBurn.debit(stack,count,original,level,pos,simulate);
    }
}
