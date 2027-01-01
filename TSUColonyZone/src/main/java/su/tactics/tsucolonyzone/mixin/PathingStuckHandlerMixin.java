package su.tactics.tsucolonyzone.mixin;

import com.minecolonies.core.entity.pathfinding.navigation.PathingStuckHandler;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import su.tactics.tsucolonyzone.PathPolicy;

@Mixin(value = PathingStuckHandler.class, remap = false)
abstract class PathingStuckHandlerMixin {
    @Redirect(method = "completeStuckAction(Lnet/minecraft/world/entity/ai/navigation/PathNavigation;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;teleportTo(DDD)V"), require = 1)
    private void tsucolonyzone$guardGoal(Mob mob, double x, double y, double z) {
        if (PathPolicy.permitsStuckTeleport(mob, x, y, z)) mob.teleportTo(x,y,z);
    }

    @Redirect(method = "tryUnstuck(Lnet/minecraft/world/entity/ai/navigation/PathNavigation;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;teleportTo(DDD)V"), require = 1)
    private void tsucolonyzone$guardSteps(Mob mob, double x, double y, double z) {
        if (PathPolicy.permitsStuckTeleport(mob, x, y, z)) mob.teleportTo(x,y,z);
    }
}
