package dk.tracks.infrastructure.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackPlacement;
import dk.tracks.domain.GradeSettings;
import dk.tracks.infrastructure.create.CurveGrades;
import dk.tracks.infrastructure.minecraft.PlayerGrades;
import dk.tracks.infrastructure.minecraft.TrackConfig;
import java.lang.ref.WeakReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = TrackPlacement.class, remap = false)
abstract class PlacementMixin {
    @Unique private static WeakReference<Level> longTracks$world = new WeakReference<>(null);
    @Unique private static BlockPos longTracks$origin;
    @Unique private static BlockState longTracks$state;

    // The first allocation is a temporary validation curve. Attach the marker
    // only to the actual extended connection, before preview and cost lookup.
    @ModifyExpressionValue(method = "tryConnect",
            at = @At(value = "NEW", ordinal = 1, target = "com/simibubi/create/content/trains/track/BezierConnection"))
    private static BezierConnection longTracks$plan(BezierConnection curve, Level level, Player player,
            BlockPos target, BlockState state,
            net.minecraft.world.item.ItemStack stack, boolean girder, boolean extended) {
        if (extended && player != null && new PlayerGrades(player).enabled()) {
            ((CurveGrades.Owner) curve).longTracks$enable(4, new PlayerGrades(player).settings());
        }
        return curve;
    }

    // The client may have dropped the first chunk by the second click. Keep
    // the last observed state for preview only. The server always re-reads it.
    @Redirect(method = "tryConnect",
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)"
                            + "Lnet/minecraft/world/level/block/state/BlockState;"))
    private static BlockState longTracks$preview(Level level, BlockPos origin, Level context, Player player,
            BlockPos target, BlockState targetState,
            net.minecraft.world.item.ItemStack stack, boolean girder, boolean extended) {
        if (!level.isClientSide) {
            return level.getBlockState(origin);
        }
        if (!level.hasChunkAt(origin)) {
            if (longTracks$world.get() == level && origin.equals(longTracks$origin)) {
                return longTracks$state;
            }
            return targetState;
        }
        if (longTracks$world.get() != level) {
            longTracks$world = new WeakReference<>(level);
        }
        longTracks$origin = origin.immutable();
        return longTracks$state = level.getBlockState(origin);
    }

    // The only consumer of this distance is Create's too_far guard. Preserve its
    // normal rejection path and all other geometry and inventory checks.
    @Redirect(method = "tryConnect",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;distSqr(Lnet/minecraft/core/Vec3i;)D"),
            expect = 1, allow = 1)
    private static double longTracks$distanceGuard(BlockPos from, Vec3i to, Level level, Player player,
            BlockPos target, BlockState state,
            net.minecraft.world.item.ItemStack stack, boolean girder, boolean extended) {
        GradeSettings settings = player == null ? TrackConfig.defaults() : new PlayerGrades(player).settings();
        BlockPos end = to instanceof BlockPos pos ? pos : new BlockPos(to.getX(), to.getY(), to.getZ());
        return settings.cappedAt(TrackConfig.limit()).permits(from, end) ? 0 : Double.POSITIVE_INFINITY;
    }
}
