package su.tactics.tsuclaimsmap;

import com.mojang.logging.LogUtils;
import dev.ftb.mods.ftbchunks.api.event.ClaimedChunkEvent;
import dev.ftb.mods.ftbteams.api.event.TeamEvent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

@Mod(value = TSUClaimsMap.MOD_ID, dist = Dist.DEDICATED_SERVER)
public final class TSUClaimsMap {
    static final String MOD_ID = "tsuclaimsmap";
    static final Logger LOG = LogUtils.getLogger();
    private volatile ClaimsBridge bridge;

    public TSUClaimsMap() {
        ClaimedChunkEvent.AFTER_CLAIM.register((source, claim) -> markDirty());
        ClaimedChunkEvent.AFTER_UNCLAIM.register((source, claim) -> markDirty());
        // Includes DISPLAY_NAME changes. Do not read FTB data in callbacks; unrelated edits are no-ops at reconciliation.
        TeamEvent.PROPERTIES_CHANGED.register(event -> markDirty());
        NeoForge.EVENT_BUS.addListener(this::started);
        NeoForge.EVENT_BUS.addListener(this::stopping);
        NeoForge.EVENT_BUS.addListener(this::postTick);
    }

    private void started(ServerStartedEvent event) {
        boolean tombstone = Boolean.getBoolean(MOD_ID + ".tombstone");
        LOG.info("TSUClaimsMap: {}", tombstone ? "empty layer only (rollback mode)" : "geometry and public display names");
        bridge = new ClaimsBridge(tombstone);
    }

    private void stopping(ServerStoppingEvent event) {
        ClaimsBridge current = bridge;
        bridge = null;
        if (current != null) current.clear();
    }

    private void markDirty() {
        ClaimsBridge current = bridge;
        if (current != null) current.signal(); // Never touch the event's source, claim or manager here.
    }

    private void postTick(ServerTickEvent.Post event) {
        ClaimsBridge current = bridge;
        if (current != null && event.getServer().isSameThread()) current.tick();
    }
}
