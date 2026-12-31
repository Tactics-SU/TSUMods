package dk.tracks.infrastructure.mixin;

import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Server-side access to the chunk cache of a loaded level. */
@Mixin(ServerChunkCache.class)
public interface CacheAccess {
    /** Returns the live distance manager. Do not retain it across unloads. */
    @Accessor("distanceManager") DistanceManager longTracks$manager();
}
