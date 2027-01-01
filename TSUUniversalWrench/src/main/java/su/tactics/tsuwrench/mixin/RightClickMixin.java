package su.tactics.tsuwrench.mixin;

import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import su.tactics.tsuwrench.WrenchClick;

@Mixin(value = CommonHooks.class, remap = false)
abstract class RightClickMixin {
    @Inject(method = "onRightClickBlock", at = @At("RETURN"), require = 1, allow = 1)
    private static void tsuwrench$afterRightClick(CallbackInfoReturnable<PlayerInteractEvent.RightClickBlock> cir) {
        WrenchClick.afterRightClickEvent(cir.getReturnValue());
    }
}
