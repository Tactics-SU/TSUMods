package dk.tracks.presentation.client.mixin;

import com.simibubi.create.content.trains.track.TrackPlacement;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Client preview state owned by Create. */
@Mixin(value = TrackPlacement.class, remap = false)
public interface HoverAccess {
    /** Returns the hovered position or null when no target is selected. */
    @Accessor("hoveringPos") static BlockPos longTracks$target() {
        throw new AssertionError();
    }
}
