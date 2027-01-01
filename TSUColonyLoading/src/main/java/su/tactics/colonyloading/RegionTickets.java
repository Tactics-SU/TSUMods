package su.tactics.colonyloading;

import com.minecolonies.core.colony.Colony;
import com.minecolonies.api.util.constant.ColonyConstants;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/** Transient tickets. No ForcedChunksSavedData, sync getChunk, or startup reattachment. */
record RegionTickets(Colony colony, ServerLevel level, boolean entities) implements Policy.Backend {
    private static final TicketType<Integer> TYPE = TicketType.create("tsucolonyloading", Integer::compare);

    public boolean nativeTicket(long pos) { return colony.getTicketedChunks().contains(pos); }

    public void finishHandoff(long pos) {
        if (Loading.claimedByAnother(colony, level, pos)) return;
        // Match checkChunkAndRegisterTicket's original forceTicks=true so that
        // NeoForge also retires this ticket from its forced-tick index.
        ChunkPos chunk = new ChunkPos(pos);
        level.getChunkSource().removeRegionTicket(ColonyConstants.KEEP_LOADED_TYPE, chunk, 2, chunk, true);
    }

    public void add(long pos) {
        level.getChunkSource().addRegionTicket(TYPE, new ChunkPos(pos), entities ? 2 : 1, colony.getID(), true);
    }

    public void remove(long pos) {
        level.getChunkSource().removeRegionTicket(TYPE, new ChunkPos(pos), entities ? 2 : 1, colony.getID(), true);
    }

    public boolean ready(long pos) {
        if (level.getChunkSource().getChunkNow(ChunkPos.getX(pos), ChunkPos.getZ(pos)) == null) return false;
        return entities ? level.areEntitiesLoaded(pos) && level.isPositionEntityTicking(new ChunkPos(pos).getWorldPosition())
                        : level.shouldTickBlocksAt(pos);
    }
}
