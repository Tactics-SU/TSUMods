package su.tactics.tsucolonyzone.mixin;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import com.minecolonies.core.entity.pathfinding.pathjobs.AbstractPathJob;
import com.minecolonies.core.entity.pathfinding.pathresults.PathResult;
import java.util.concurrent.ExecutorService;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.tsucolonyzone.PathSnapshotTarget;
import su.tactics.tsucolonyzone.PathPolicy;

@Mixin(value = PathResult.class, remap = false)
abstract class PathResultMixin {
    @Inject(method = "startJob(Ljava/util/concurrent/ExecutorService;)V", at = @At("HEAD"), require = 1)
    private void tsucolonyzone$snapshot(ExecutorService executor, CallbackInfo ci) {
        AbstractPathJob job = ((PathResult<?>)(Object)this).getJob();
        if (job != null && job.getEntity() instanceof AbstractEntityCitizen citizen && job.getActualWorld() instanceof ServerLevel level) {
            ((PathSnapshotTarget) job).tsucolonyzone$capture(PathPolicy.capture(level, citizen));
        }
    }
}
