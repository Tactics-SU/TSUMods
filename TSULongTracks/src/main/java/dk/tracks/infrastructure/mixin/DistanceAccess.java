package dk.tracks.infrastructure.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.Ticket;
import net.minecraft.util.SortedArraySet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Server-thread view used to distinguish external tickets from our own. */
@Mixin(DistanceManager.class)
public interface DistanceAccess {
    /** Returns live tickets. Read only during the current tick and never mutate the sets. */
    @Accessor("tickets") Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> longTracks$tickets();
}
