package dk.tracks.mixin;

import com.simibubi.create.content.trains.track.TrackPlacement;
import net.minecraft.core.BlockPos;
import com.simibubi.create.content.trains.track.BezierConnection;
import dk.tracks.SmartGrade;


import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Unique;
import java.lang.ref.WeakReference;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = TrackPlacement.class, remap = false)
abstract class PlacementMixin {
    @Unique private static WeakReference<Level> longTracks$world = new WeakReference<>(null);
    @Unique private static BlockPos longTracks$origin;
    @Unique private static BlockState longTracks$state;

    // The first allocation is a temporary validation curve. Attach the marker
    // only to the actual extended connection, before preview and cost lookup.
    @ModifyExpressionValue(method = "tryConnect", at = @At(value = "NEW", ordinal = 1,
            target = "com/simibubi/create/content/trains/track/BezierConnection"))
    private static BezierConnection longTracks$plan(BezierConnection curve, Level level,
            Player player, BlockPos target, BlockState state, net.minecraft.world.item.ItemStack stack,
            boolean girder, boolean extended) {
        if (extended && dk.tracks.GradeMode.enabled(player)) ((SmartGrade.Owner)curve).longTracks$enable(4,dk.tracks.GradeSettings.get(player));
        return curve;
    }

    // The client may have dropped the first chunk by the second click. Keep
    // the last observed state for preview only. The server always re-reads it.
    @Redirect(method = "tryConnect", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private static BlockState longTracks$preview(Level level, BlockPos origin, Level context,
            Player player, BlockPos target, BlockState targetState,
            net.minecraft.world.item.ItemStack stack, boolean girder, boolean extended) {
        if (!level.isClientSide) return level.getBlockState(origin);
        if (!level.hasChunkAt(origin)) {
            if (longTracks$world.get() == level && origin.equals(longTracks$origin))
                return longTracks$state;
            return targetState;
        }
        if (longTracks$world.get() != level) longTracks$world = new WeakReference<>(level);
        longTracks$origin = origin.immutable();
        return longTracks$state = level.getBlockState(origin);
    }

    // The only consumer of this distance is Create's too_far guard. Preserve its
    // normal rejection path and all other geometry and inventory checks.
    @Redirect(method = "tryConnect", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;distSqr(Lnet/minecraft/core/Vec3i;)D"), expect = 1, allow = 1)
    private static double longTracks$distanceGuard(BlockPos from, Vec3i to, Level level,
            Player player, BlockPos target, BlockState state, net.minecraft.world.item.ItemStack stack,
            boolean girder, boolean extended) {
        var settings=player==null?dk.tracks.GradeSettings.DEFAULT:dk.tracks.GradeSettings.get(player);
        return settings.permits(from,to) ? 0 : Double.POSITIVE_INFINITY;
    }
}
