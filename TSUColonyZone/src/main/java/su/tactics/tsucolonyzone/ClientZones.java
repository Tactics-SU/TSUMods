package su.tactics.tsucolonyzone;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

public final class ClientZones {
    private static final Map<BlockPos, AABB> VOLUMES = new HashMap<>();
    private static ResourceLocation dimension;

    private ClientZones() {}

    @EventBusSubscriber(modid = TSUColonyZone.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        @SubscribeEvent public static void register(FMLClientSetupEvent e) {
            ZoneNet.onClient(ClientZones::panel, ClientZones::preview);
        }
    }

    @EventBusSubscriber(modid = TSUColonyZone.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
    public static final class Events {
        @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e) {
            dimension = null;
            VOLUMES.clear();
        }
        @SubscribeEvent public static void render(RenderLevelStageEvent e) {
            if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || VOLUMES.isEmpty() || !inDimension(dimension)) return;
            var camera = e.getCamera().getPosition();
            var near = new AABB(camera, camera).inflate(128);
            var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
            var layer = RenderType.lines();
            var vertices = buffers.getBuffer(layer);
            for (AABB volume : VOLUMES.values()) {
                if (volume.intersects(near) && e.getFrustum().isVisible(volume)) {
                    LevelRenderer.renderLineBox(e.getPoseStack(), vertices, volume.move(-camera.x, -camera.y, -camera.z), 1f, 0.18f, 0.13f, 0.95f);
                }
            }
            buffers.endBatch(layer);
        }
    }

    private static boolean inDimension(ResourceLocation target) {
        var level = Minecraft.getInstance().level;
        return level != null && level.dimension().location().equals(target);
    }
    private static void panel(ZoneNet.Panel payload) {
        var mc = Minecraft.getInstance();
        if (payload.opens()) {
            if (inDimension(payload.dimension())) mc.setScreen(new ZoneScreen(payload.dimension(), payload.zone()));
        } else if (mc.screen instanceof ZoneScreen screen && screen.dimension.equals(payload.dimension()) && screen.zone().anchor().equals(payload.anchor())) {
            if (payload.closes()) mc.setScreen(null);
            else if (inDimension(payload.dimension())) screen.update(payload.zone());
        }
    }
    private static void preview(ZoneNet.Preview payload) {
        if (!inDimension(payload.dimension())) return;
        if (payload.reset() || !payload.dimension().equals(dimension)) VOLUMES.clear();
        dimension = payload.dimension();
        for (Zone z : payload.zones()) VOLUMES.put(z.anchor(), z.volume());
    }
}
