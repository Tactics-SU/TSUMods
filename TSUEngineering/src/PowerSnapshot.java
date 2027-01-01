package su.tactics.engineering.api;

import net.minecraft.core.BlockPos;

/** Passive server snapshot. READY includes empty buffers and stored excess after downsizing.
 * Otherwise input is null and both FE values are zero. */
public record PowerSnapshot(State state, BlockPos input, int storedFE, int capacityFE) {
    public enum State { READY, INVALID, UNAVAILABLE, CONFLICT }
}
