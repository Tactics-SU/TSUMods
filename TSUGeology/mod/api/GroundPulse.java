package tsu.geology.mod.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;

/** Synchronous NeoForge GAME bus, server thread. Source block, dimension via level,
 * level game time in ticks and unitless source intensity (0,1]. No propagation or replay.
 * Do not retain the level or load chunks. Consumers decide what, if anything, responds. */
public final class GroundPulse extends Event {
    public enum Kind { LEGACY, MAG, EM, GR, SEIS, QUARRY }
    private final Kind kind;
    public Kind kind(){return kind;}
    private final ServerLevel level;
    private final BlockPos source;
    private final long tick;
    private final double intensity;
    public GroundPulse(ServerLevel level,BlockPos source,long tick,double intensity){
        this(level,source,tick,intensity,Kind.LEGACY);
    }
    public GroundPulse(ServerLevel level,BlockPos source,long tick,double intensity,Kind kind){
        this.kind=java.util.Objects.requireNonNull(kind);
        this.level=level;this.source=source.immutable();this.tick=tick;this.intensity=intensity;
    }
    public ServerLevel level(){return level;}
    public BlockPos source(){return source;}
    public long tick(){return tick;}
    public double intensity(){return intensity;}
}
