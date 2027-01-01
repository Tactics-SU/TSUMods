package su.tactics.colonyloading.mixin;

import com.minecolonies.api.colony.ColonyState;
import com.minecolonies.api.util.constant.ColonyConstants;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import com.minecolonies.core.colony.Colony;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import su.tactics.colonyloading.ColonyData;
import su.tactics.colonyloading.Loading;

@Mixin(value = Colony.class, remap = false)
public abstract class ColonyMixin implements ColonyData {
    @Unique private CompoundTag tsucl$options = new CompoundTag();
    @Override public CompoundTag tsucl$get() { return tsucl$options; }
    @Override public void tsucl$set(CompoundTag data) { tsucl$options = data; }

    @Inject(method = "read", at = @At("RETURN"))
    private void tsucl$read(CompoundTag in, HolderLookup.Provider provider, CallbackInfo ci) {
        tsucl$options = in.getCompound("tsucolonyloading").copy();
    }

    @Inject(method = "write", at = @At("RETURN"))
    private void tsucl$write(CompoundTag out, HolderLookup.Provider provider, CallbackInfoReturnable<CompoundTag> ci) {
        if (!tsucl$options.isEmpty()) ci.getReturnValue().put("tsucolonyloading", tsucl$options.copy());
    }

    @Inject(method = "updateState", at = @At("RETURN"), cancellable = true)
    private void tsucl$activity(CallbackInfoReturnable<ColonyState> ci) {
        if (ci.getReturnValue() != ColonyState.ACTIVE && Loading.active((Colony)(Object)this)) {
            ci.setReturnValue(ColonyState.ACTIVE);
        }
    }

    // MineColonies has priority. Relinquish just our own overlapping ticket.
    @Inject(method = "checkChunkAndRegisterTicket", at = @At("RETURN"))
    private void tsucl$native(long pos, LevelChunk chunk, CallbackInfo ci) {
        Loading.nativeAdded((Colony)(Object)this, pos);
    }

    // Intercept only the expiry call. MineColonies still updates its timer,
    // pending unload list and ticketedChunks normally; do not intercept other mods.
    @Redirect(method = "updateChunkLoadTimer", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/server/level/ServerChunkCache;removeRegionTicket(Lnet/minecraft/server/level/TicketType;Lnet/minecraft/world/level/ChunkPos;ILjava/lang/Object;)V"), require = 1, allow = 1)
    private <T> void tsucl$expire(ServerChunkCache cache, TicketType<T> type, ChunkPos pos, int radius, T key) {
        if (type == ColonyConstants.KEEP_LOADED_TYPE && radius == 2 && pos.equals(key)
            && Loading.beginHandoff((Colony)(Object)this, cache, pos.toLong())) return;
        cache.removeRegionTicket(type, pos, radius, key);
    }

    @Inject(method = "updateChunkLoadTimer", at = @At("RETURN"))
    private void tsucl$timer(CallbackInfo ci) {
        Loading.dirty();
    }
}
