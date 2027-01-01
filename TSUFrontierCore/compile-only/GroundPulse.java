package tsu.geology.mod.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;

/** Compile-only surface consumed by Core. Never package this class. */
public final class GroundPulse extends Event {
    private GroundPulse() {}
    public ServerLevel level() { throw new UnsupportedOperationException(); }
    public BlockPos source() { throw new UnsupportedOperationException(); }
    public long tick() { throw new UnsupportedOperationException(); }
}
