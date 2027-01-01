package su.tactics.tsuwrench.api.v1;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import su.tactics.tsuwrench.BreakTransaction;

/** Optional hook for a cooperating owner; do not make your normal block class link this if Wrench is optional. */
public final class WrenchRemovalV1 {
    private WrenchRemovalV1() {}

    /**
     * During synchronous removal of this exact API target, skip only the local content spill that
     * the packed item replaces. Always perform the rest of normal removal, including unregistering
     * the machine, invalidating capabilities and notifying neighbors. False on all other removals.
     */
    public static boolean replacesContents(Level level, BlockPos pos, BlockState oldState, BlockEntity oldEntity) {
        return BreakTransaction.replacesExternalContents(level, pos, oldState, oldEntity);
    }
}
