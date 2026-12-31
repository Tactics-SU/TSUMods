package dk.tracks;

import dk.tracks.infrastructure.minecraft.ArcTickets;
import dk.tracks.infrastructure.minecraft.PlayerGrades;
import dk.tracks.infrastructure.minecraft.TrackConfig;
import dk.tracks.presentation.client.ClientConfig;
import dk.tracks.presentation.client.GradeControls;
import dk.tracks.presentation.network.GradeNetwork;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;

@Mod("tsulongtracks")
public final class LongTracks {
    public LongTracks(IEventBus modBus, ModContainer container) {
        TrackConfig.register(container);
        var network = new GradeNetwork(PlayerGrades::new);
        modBus.addListener(network::register);
        NeoForge.EVENT_BUS.register(network);

        var tickets = new ArcTickets();
        NeoForge.EVENT_BUS.addListener(tickets::tick);
        NeoForge.EVENT_BUS.addListener(tickets::unload);

        if (FMLEnvironment.dist.isClient()) {
            ClientConfig.register(container);
            GradeControls.register(modBus, PlayerGrades::new, TrackConfig::defaults, TrackConfig::limit);
        }
    }
}
