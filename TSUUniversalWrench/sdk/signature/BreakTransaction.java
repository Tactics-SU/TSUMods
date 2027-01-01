package su.tactics.tsuwrench;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Compile-time signature only. Never include this class in either JAR. */
public final class BreakTransaction {
    public static boolean replacesExternalContents(Level level, BlockPos pos, BlockState state, BlockEntity entity) {
        throw new UnsupportedOperationException("Compile-only signature");
    }
}
