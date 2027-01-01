package su.tactics.engineering.api;

import net.minecraft.core.BlockPos;

/** Actual absolute shaft RPM, zero if unavailable. Problem position is absent for global errors. */
public record WorkResult(State state, int work, float rpm, BlockPos problem) {
    public WorkResult(State state,int work) { this(state,work,0,null); }
    public enum State {
        UNLOADED, INCOMPLETE, MISSING_PORT, EXTRA_PORT, MISSING_DRIVE,
        BUSY, IDLE, STOPPED, OVERLOADED, TOO_SLOW, RUNNING, ALREADY_TICKED, MISSING_MODULE, OBSTRUCTED
    }
}
