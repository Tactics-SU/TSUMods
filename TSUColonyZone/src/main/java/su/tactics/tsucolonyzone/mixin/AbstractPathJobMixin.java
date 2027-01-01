package su.tactics.tsucolonyzone.mixin;

import com.minecolonies.core.entity.pathfinding.MNode;
import com.minecolonies.core.entity.pathfinding.pathjobs.AbstractPathJob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;
import su.tactics.tsucolonyzone.PathSnapshotTarget;
import su.tactics.tsucolonyzone.PathPolicy;

@Mixin(value = AbstractPathJob.class, remap = false)
abstract class AbstractPathJobMixin implements PathSnapshotTarget {
    @Unique private PathPolicy.Snapshot tsucolonyzone$snapshot = PathPolicy.Snapshot.EMPTY;

    @Override public final void tsucolonyzone$capture(PathPolicy.Snapshot snapshot) {
        tsucolonyzone$snapshot = snapshot;
    }

    // Both createNode and updateNode follow this single invocation. Locals 5..7 are the
    // corrected candidate coordinates (after step/ladder/drop adjustments, not raw deltas).
    @Inject(method = "exploreInDirection(Lcom/minecolonies/core/entity/pathfinding/MNode;III)V",
        at = @At(value = "INVOKE", target = "Lcom/minecolonies/core/entity/pathfinding/pathjobs/AbstractPathJob;computeCost(Lcom/minecolonies/core/entity/pathfinding/MNode;IIIZZZZZZZLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;III)D"),
        locals = LocalCapture.CAPTURE_FAILHARD, cancellable = true, require = 1)
    private void tsucolonyzone$filterEdge(MNode from, int dx, int dy, int dz, CallbackInfo ci, int x, int y, int z) {
        if (!tsucolonyzone$snapshot.permitsNode(from.x, from.y, from.z, x, y, z)) ci.cancel();
    }
}
