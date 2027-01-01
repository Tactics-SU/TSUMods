package su.tactics.tsufixes.mixin.creatingspace;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.level.SleepFinishedTimeEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.rae.creatingspace.content.event.CSEventHandler", remap = false)
public abstract class OverworldSleepMixin {
    @Inject(method = "playerSleeping(Lnet/neoforged/neoforge/event/level/SleepFinishedTimeEvent;)V",
            at = @At("HEAD"), cancellable = true, require = 1)
    private static void tsufixes$deferOverworldTime(SleepFinishedTimeEvent event, CallbackInfo ci) {
        if (event.getLevel() instanceof ServerLevel level && Level.OVERWORLD.equals(level.dimension())) {
            // ServerLevel applies the final event time after all listeners. Setting it here makes
            // later listeners (Spectrum in particular) see dawn while handling a night sleep.
            ci.cancel();
        }
    }
}
