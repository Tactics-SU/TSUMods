package su.tactics.tsuwrench.mixin;

import aztech.modern_industrialization.MI;
import aztech.modern_industrialization.blocks.WrenchableBlockEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import su.tactics.tsuwrench.WrenchClick;

@Mixin(value = MI.class, remap = false)
abstract class MiWrenchListenerMixin {
    @WrapOperation(method = "lambda$new$3", at = @At(value = "INVOKE", target =
            "Laztech/modern_industrialization/blocks/WrenchableBlockEntity;useWrench(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)Z"), require = 1, allow = 1)
    private static boolean tsuwrench$defer(WrenchableBlockEntity be, Player player, InteractionHand hand,
                                          BlockHitResult hit, Operation<Boolean> original,
                                          PlayerInteractEvent.RightClickBlock event) {
        return !WrenchClick.deferMiRotation(event) && original.call(be, player, hand, hit);
    }
}
