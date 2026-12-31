package dk.tracks.presentation.client;

import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackRenderer;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import dk.tracks.application.IGradedCurve;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = "tsulongtracks", value = Dist.CLIENT)
public final class CurveRenderer {
    private static final List<BezierConnection> nearby = new ArrayList<>();
    private static ClientLevel world;
    private static int ticks;

    // One owner for the entire lifetime of long connections. Switching when the
    // endpoint chunk arrives leaves gaps while Flywheel rebuilds its instances.
    public static boolean managed(BezierConnection curve) {
        int threshold = ClientConfig.MANAGED_DISTANCE.getAsInt();
        return ((IGradedCurve) curve).longTracks$grade() != null
                || curve.bePositions.getFirst().distSqr(curve.bePositions.getSecond()) > threshold * threshold;
    }

    @SubscribeEvent
    public static void unload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        if (world == event.getLevel()) {
            nearby.clear();
            world = null;
            ticks = 0;
        }
    }

    @SubscribeEvent
    public static void update(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (world == mc.level && ++ticks % ClientConfig.REFRESH.getAsInt() != 0) {
            return;
        }
        world = mc.level;
        nearby.clear();
        if (world == null || mc.getCameraEntity() == null) {
            return;
        }
        Vec3 camera = mc.getCameraEntity().position();
        double range = 16 * (mc.options.getEffectiveRenderDistance() + ClientConfig.MARGIN.getAsInt());
        // The graph is synchronized independently of the primary block entity.
        for (var graph : CreateClient.RAILWAYS.trackNetworks.values()) {
            for (var node : graph.getNodes()) {
                if (node.getDimension() != world.dimension()) {
                    continue;
                }
                for (var edge : graph.getConnectionsFrom(graph.locateNode(node)).values()) {
                    if (!edge.isTurn()) {
                        continue;
                    }
                    var curve = edge.getTurn();
                    if (!curve.isPrimary() || curve.getBounds().distanceToSqr(camera) > range * range) {
                        continue;
                    }
                    nearby.add(curve);
                }
            }
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || nearby.isEmpty()) {
            return;
        }
        var mc = Minecraft.getInstance();
        if (world == null || world != mc.level) {
            return;
        }
        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var type = RenderType.cutoutMipped();
        boolean drew = false;
        for (var curve : nearby) {
            if (!event.getFrustum().isVisible(curve.getBounds().inflate(2))) {
                continue;
            }
            var start = curve.bePositions.getFirst();
            // Leave visible short stock connections to Create, including its Flywheel instances.
            if (!managed(curve) && world.hasChunkAt(start) && world.getBlockEntity(start) instanceof TrackBlockEntity
                    && (VisualizationManager.supportsVisualization(world)
                            || Vec3.atCenterOf(start).closerThan(camera, 192))) {
                continue;
            }
            pose.pushPose();
            pose.translate(start.getX() - camera.x, start.getY() - camera.y, start.getZ() - camera.z);
            TrackRenderer.renderBezierTurn(world, curve, pose, buffers.getBuffer(type));
            pose.popPose();
            drew = true;
        }
        if (drew) {
            buffers.endBatch(type);
        }
    }
}
