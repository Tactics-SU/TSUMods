package su.tactics.tsucolonyzone.mixin;

import com.minecolonies.core.entity.pathfinding.PathFindingStatus;
import com.minecolonies.core.entity.pathfinding.navigation.AbstractAdvancedPathNavigate;
import com.minecolonies.core.entity.pathfinding.navigation.MinecoloniesAdvancedPathNavigate;
import com.minecolonies.core.entity.pathfinding.pathjobs.AbstractPathJob;
import com.minecolonies.core.entity.pathfinding.pathresults.PathResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsucolonyzone.RouteReset;

@Mixin(value = MinecoloniesAdvancedPathNavigate.class, remap = false)
abstract class MinecoloniesAdvancedPathNavigateMixin extends AbstractAdvancedPathNavigate implements RouteReset.Target {
    @Shadow private PathResult<? extends AbstractPathJob> pathResult;
    @Unique private RouteReset tsucolonyzone$routeReset;

    protected MinecoloniesAdvancedPathNavigateMixin(Mob mob, Level level) { super(mob, level); }

    @Override public RouteReset.Outcome tsucolonyzone$resetRoutes(RouteReset.Selection selection) {
        if (tsucolonyzone$routeReset == null) tsucolonyzone$routeReset = new RouteReset();
        return tsucolonyzone$routeReset.request((MinecoloniesAdvancedPathNavigate)(Object)this, selection,
            this::tsucolonyzone$stopActive);
    }

    @Unique private void tsucolonyzone$stopActive(boolean keepPending) {
        // In 1.1.1420 the superclass stop only clears the installed Path. The override also cancels pathResult.
        if (keepPending) super.stop();
        else ((MinecoloniesAdvancedPathNavigate)(Object)this).stop();
    }

    @Inject(method = "processCompletedCalculationResult()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void tsucolonyzone$beforeAccept(CallbackInfo ci) {
        if (tsucolonyzone$routeReset == null ||
            !tsucolonyzone$routeReset.beforeAccept((MinecoloniesAdvancedPathNavigate)(Object)this)) return;
        // This is the pending result checked immediately above, on the same thread. Leave any installed Path intact.
        pathResult.cancel();
        pathResult.setStatus(PathFindingStatus.CANCELLED);
        pathResult = null;
        ci.cancel();
    }

    @Inject(method = "processCompletedCalculationResult()V", at = @At("RETURN"), require = 1)
    private void tsucolonyzone$afterAccept(CallbackInfo ci) {
        if (tsucolonyzone$routeReset != null) tsucolonyzone$routeReset.afterAccept((MinecoloniesAdvancedPathNavigate)(Object)this);
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void tsucolonyzone$beforeTick(CallbackInfo ci) {
        if (tsucolonyzone$routeReset != null &&
            tsucolonyzone$routeReset.beforeTick((MinecoloniesAdvancedPathNavigate)(Object)this,
                this::tsucolonyzone$stopActive)) ci.cancel();
    }
}
