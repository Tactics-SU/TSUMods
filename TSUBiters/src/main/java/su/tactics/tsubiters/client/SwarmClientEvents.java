package su.tactics.tsubiters.client;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import su.tactics.tsubiters.waves.SwarmPayload;

@EventBusSubscriber(modid = "tsubiters", value = Dist.CLIENT)
public final class SwarmClientEvents {
    private static final SwarmClientCache<ClientPacketListener> CACHE = new SwarmClientCache<>();
    private static boolean checkedMap;

    private SwarmClientEvents() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        SwarmPayload.setClientHandler(SwarmClientEvents::receive);
    }

    private static void receive(SwarmPayload payload, IPayloadContext context) {
        ClientPacketListener active = activeListener(Minecraft.getInstance());
        if (active != null && context.listener() == active) CACHE.accept(active, payload);
    }

    @SubscribeEvent
    public static void login(ClientPlayerNetworkEvent.LoggingIn event) {
        var player = event.getPlayer();
        CACHE.login(player.connection, player.level().dimension().location().toString());
        // Xaero assigns its render handler in deferred client setup, before play login.
        if (checkedMap) return;
        checkedMap = true;
        ModList.get().getModContainerById("xaeroworldmap").ifPresent(mod -> {
            try {
                if (!XaeroSwarmOverlay.install())
                    LogUtils.getLogger().warn("TSUBiters swarm overlay disabled: Xaero render handler not initialized");
            } catch (LinkageError | ReflectiveOperationException failure) {
                LogUtils.getLogger().warn("TSUBiters swarm overlay disabled: incompatible Xaero classes", failure);
            }
        });
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        var player = event.getPlayer();
        CACHE.logout(player == null ? null : player.connection);
    }

    @SubscribeEvent
    public static void respawn(ClientPlayerNetworkEvent.Clone event) {
        var player = event.getNewPlayer();
        CACHE.changeLevel(player.connection, player.level().dimension().location().toString());
    }

    static SwarmPayload visible(String mapDimension) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientPacketListener active = activeListener(minecraft);
        return active == null ? null
                : CACHE.visible(active, minecraft.level.dimension().location().toString(), mapDimension);
    }

    private static ClientPacketListener activeListener(Minecraft minecraft) {
        ClientPacketListener listener = minecraft.getConnection();
        return listener != null && minecraft.level != null && listener.getConnection().isConnected() ? listener : null;
    }
}
