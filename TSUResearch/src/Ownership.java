package su.tactics.research;

import java.util.UUID;
import dev.ftb.mods.ftbchunks.api.FTBChunksAPI;
import dev.ftb.mods.ftblibrary.math.ChunkDimPos;
import dev.ftb.mods.ftbteams.api.FTBTeamsAPI;
import dev.ftb.mods.ftbteams.api.Team;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.level.BlockEvent;

final class Ownership {
    static final UUID SERVER = new UUID(0,0);
    private static final String PLACER = "tsuresearch:placer";
    private static final boolean TEAMS = ModList.get().isLoaded("ftbteams");
    private static final boolean CLAIMS = ModList.get().isLoaded("ftbchunks");

    static void placed(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) return;
        var be = level.getBlockEntity(event.getPos());
        if (!(be instanceof CrafterBlockEntity)) return;
        // Remember the placer even inside a claim, for a later unclaim.
        be.getPersistentData().putUUID(PLACER, player.getUUID());
        be.setChanged();
    }

    static UUID player(ServerPlayer player) {
        if (!TEAMS) return SERVER;
        return player == null ? null : Teams.of(player.getUUID());
    }

    static UUID machine(BlockEntity be, UUID placer) {
        if (!TEAMS) return SERVER;
        if (be == null) return null;
        if (CLAIMS) {
            if (!Claims.ready()) return null;
            UUID id = Claims.at(be);
            if (id != null) return id;
        }
        if (be instanceof CrafterBlockEntity) {
            var tag = be.getPersistentData();
            placer = tag.hasUUID(PLACER) ? tag.getUUID(PLACER) : null;
        }
        return placer == null ? null : Teams.of(placer);
    }

    // Only load the optional APIs when the corresponding mod is present.
    private static final class Teams {
        static UUID of(UUID player) {
            var api = FTBTeamsAPI.api();
            return api.isManagerLoaded() ? api.getManager().getTeamForPlayerID(player).map(Team::getId).orElse(null) : null;
        }
    }

    private static final class Claims {
        static boolean ready() { return FTBChunksAPI.api().isManagerLoaded(); }
        static UUID at(BlockEntity be) {
            var chunk = FTBChunksAPI.api().getManager().getChunk(new ChunkDimPos(be.getLevel(),be.getBlockPos()));
            return chunk == null ? null : chunk.getTeamData().getTeam().getId();
        }
    }
}
