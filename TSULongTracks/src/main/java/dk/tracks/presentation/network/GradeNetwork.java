package dk.tracks.presentation.network;

import com.simibubi.create.content.trains.track.TrackPlacement;
import dk.tracks.application.IGradePlayer;
import java.util.function.Function;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class GradeNetwork {
    private final Function<Player, IGradePlayer> players;

    public GradeNetwork(Function<Player, IGradePlayer> players) {
        this.players = players;
    }

    private void sync(Player player) {
        if (player instanceof ServerPlayer server) {
            PacketDistributor.sendToPlayer(server, new SettingsPayload(players.apply(server).settings()));
        }
    }

    @SubscribeEvent
    public void join(PlayerEvent.PlayerLoggedInEvent e) {
        sync(e.getEntity());
    }

    @SubscribeEvent
    public void respawn(PlayerEvent.PlayerRespawnEvent e) {
        sync(e.getEntity());
    }

    @SubscribeEvent
    public void dimension(PlayerEvent.PlayerChangedDimensionEvent e) {
        sync(e.getEntity());
    }

    public void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("5");
        registrar.playToServer(GradeMode.TYPE, GradeMode.CODEC, (mode, ctx) -> {
            IGradePlayer session = players.apply(ctx.player());
            if (session.selecting()) {
                session.setEnabled(mode.smart());
            }
        });
        registrar.playBidirectional(SettingsPayload.TYPE, SettingsPayload.CODEC, (payload, ctx) -> {
            Player player = ctx.player();
            IGradePlayer session = players.apply(player);
            if (player instanceof ServerPlayer) {
                payload.settings().ifPresent(session::request);
                sync(player);
            } else {
                payload.settings().ifPresent(settings -> {
                    session.store(settings);
                    TrackPlacement.cached = null;
                });
            }
        });
    }
}
