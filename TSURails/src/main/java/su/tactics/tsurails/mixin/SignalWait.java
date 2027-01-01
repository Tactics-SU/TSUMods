package su.tactics.tsurails.mixin;

import com.minecolonies.core.entity.pathfinding.navigation.AbstractAdvancedPathNavigate;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A red light is not a stuck or broken path. Suppress only the navigation tick of its mounted rider. */
@Pseudo @Mixin(targets="com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate",remap=false)
abstract class SignalWait {
    @Inject(method="tick()V",at=@At("HEAD"),cancellable=true)
    private void tsurails$wait(CallbackInfo ci){var mob=((AbstractAdvancedPathNavigate)(Object)this).getOurEntity();
        if(mob.getVehicle() instanceof AbstractMinecart cart && cart.getPersistentData().contains("tsurails:waiting"))ci.cancel();}
}
