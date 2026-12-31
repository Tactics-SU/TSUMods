package dk.tracks.presentation.client.mixin;

import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackPlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Client preview of an in-progress placement. */
@Mixin(value = TrackPlacement.PlacementInfo.class, remap = false)
public interface PlacementAccess {
    /** Returns the current curve or null before a curve is available. */
    @Accessor("curve") BezierConnection longTracks$curve();
}
