package dk.tracks.presentation.client.mixin;

import com.simibubi.create.content.trains.track.TrackPlacement;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = TrackPlacement.class, remap = false)
public interface HoverAccess {
    @Accessor("hoveringPos") static BlockPos longTracks$target() {
        throw new AssertionError();
    }
}
