package dk.tracks.presentation.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlockEntity;
import com.simibubi.create.content.trains.track.TrackRenderer;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import dk.tracks.application.IGradedCurve;
import dk.tracks.application.NetworkScan;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = "tsulongtracks", value = Dist.CLIENT)
public final class CurveRenderer {
    private static List<BezierConnection> nearby = List.of();
    private static List<BezierConnection> pending;
    private static NetworkScan<TrackGraph, TrackNodeLocation, TrackEdge> scan;
    private static Vec3 origin;
    private static double rangeSquared;
    private static ClientLevel world;
    private static int ticks;

    // One owner for the entire lifetime of long connections. Switching when the
    // endpoint chunk arrives leaves gaps while Flywheel rebuilds its instances.
    public static boolean managed(BezierConnection curve) {
        int threshold = ClientConfig.MANAGED_DISTANCE.getAsInt();
        return ((IGradedCurve) curve).longTracks$grade().isPresent()
                || curve.bePositions.getFirst().distSqr(curve.bePositions.getSecond()) > threshold * threshold;
    }

    @SubscribeEvent
    public static void unload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        if (world == event.getLevel()) {
            reset(null);
        }
    }

    private static void reset(ClientLevel level) {
        world = level;
        ticks = 0;
        scan = null;
        pending = null;
        nearby = List.of();
    }

    @SubscribeEvent
    public static void update(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (world != mc.level || mc.getCameraEntity() == null) {
            reset(mc.level);
        }
        if (world == null || mc.getCameraEntity() == null) {
            return;
        }
        boolean refresh = ticks++ % ClientConfig.REFRESH.getAsInt() == 0;
        if (scan == null) {
            if (!refresh) {
                return;
            }
            origin = mc.getCameraEntity().position();
            double range = 16 * (mc.options.getEffectiveRenderDistance() + ClientConfig.MARGIN.getAsInt());
            rangeSquared = range * range;
            pending = new ArrayList<>();
            scan = new NetworkScan<>(CreateClient.RAILWAYS.trackNetworks.values(), TrackGraph::getNodes,
                    (graph, node) -> node.getDimension() == world.dimension()
                            ? graph.getConnectionsFrom(graph.locateNode(node)).values() : List.of());
        }
        NetworkScan.Status status = scan.advance(ClientConfig.SCAN_BUDGET.getAsInt(), CurveRenderer::collect);
        if (status == NetworkScan.Status.COMPLETE) {
            nearby = pending;
        }
        if (status != NetworkScan.Status.BUSY) {
            scan = null;
            pending = null;
        }
    }

    private static void collect(TrackNodeLocation node, TrackEdge edge) {
        if (!edge.isTurn()) {
            return;
        }
        BezierConnection curve = edge.getTurn();
        if (curve.isPrimary() && curve.getBounds().distanceToSqr(origin) <= rangeSquared) {
            pending.add(curve);
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || nearby.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (world == null || world != mc.level) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType type = RenderType.cutoutMipped();
        boolean drew = false;
        for (BezierConnection curve : nearby) {
            if (!event.getFrustum().isVisible(curve.getBounds().inflate(2))) {
                continue;
            }
            BlockPos start = curve.bePositions.getFirst();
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
