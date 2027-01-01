package su.tactics.engineering.api;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;

/** Server-side assembly observation, not a reservation. Only READY has a type and 1..8 modules.
 * NONE is a valid flat layout. MIXED points at a conflicting module, not a suggested removal.
 * A global problem (e.g. all eight slots empty) has no specific position. */
public record ModuleSnapshot(State state, Block type, int count, BlockPos problem) {
    public enum State { READY, NONE, MISSING, MIXED, OBSTRUCTED, INCOMPLETE, UNLOADED }
    public ModuleSnapshot {
        if (state == null || (state == State.READY
                ? type == null || count < 1 || count > 8 || problem != null
                : type != null || count != 0)) throw new IllegalArgumentException("Invalid module snapshot");
        if (problem != null) problem = problem.immutable();
    }
}
