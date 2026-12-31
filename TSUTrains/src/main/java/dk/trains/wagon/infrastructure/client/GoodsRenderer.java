package dk.trains.wagon.infrastructure.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;

import dk.trains.wagon.infrastructure.Bin;
import dk.trains.wagon.infrastructure.CargoEngine;
import dk.trains.wagon.infrastructure.Engine;
import dk.trains.wagon.infrastructure.Goods;
import dk.trains.wagon.infrastructure.Layout;
import dk.trains.wagon.infrastructure.Trains;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

public final class GoodsRenderer implements BlockEntityRenderer<Goods.Store> {
    private static final PartialModel[] MODELS =
            IntStream.range(0, 5)
                    .mapToObj(
                            i ->
                                    PartialModel.of(
                                            ResourceLocation.fromNamespaceAndPath(
                                                    "tsutrains", "block/load_" + i)))
                    .toArray(PartialModel[]::new);

    public static void init(IEventBus bus) {
        bus.addListener(
                (EntityRenderersEvent.RegisterRenderers e) ->
                        e.registerBlockEntityRenderer(
                                Trains.GOODS.get(), ctx -> new GoodsRenderer()));
    }

    private final RandomSource random = RandomSource.create(0);

    @Override
    public AABB getRenderBoundingBox(Goods.Store store) {
        var box = new AABB(store.getBlockPos()).inflate(2, 2, 2);
        var floor = store.getLevel().getBlockState(store.getBlockPos().below());
        if (!floor.hasProperty(Engine.BACK)) {
            return box;
        }
        var back = floor.getValue(Engine.BACK);
        int d = 20 / store.getBlockState().getValue(Bin.COUNT) - 5;
        return box.expandTowards(d * back.getStepX(), 0, d * back.getStepZ());
    }

    // Reuse static cargo quads while the baked model is unchanged. Resource reload replaces the
    // model.
    private final BakedModel[] baked = new BakedModel[MODELS.length];
    private final List<List<BakedQuad>> quads =
            new ArrayList<>(Collections.nCopies(MODELS.length, null));

    private void draw(int type, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        var vertices = buffers.getBuffer(RenderType.cutout());
        var model = MODELS[type].get();
        if (baked[type] != model) {
            baked[type] = model;
            quads.set(type, List.copyOf(model.getQuads(null, null, random)));
        }
        for (var quad : quads.get(type)) {
            vertices.putBulkData(pose.last(), quad, 1, 1, 1, 1, light, overlay);
        }
    }

    private static final float[] HEIGHTS = {1.14f, .94f, 1.21f, .85f, 1.04f};

    @Override
    public void render(
            Goods.Store store,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        if (store.visibleGroups() == 0) {
            return;
        }
        var floor = store.getLevel().getBlockState(store.getBlockPos().below());
        if (!floor.hasProperty(Engine.BACK)) {
            return;
        }
        pose.pushPose();
        pose.translate(.5, .52, .5);
        pose.mulPose(Axis.YP.rotationDegrees(-floor.getValue(Engine.BACK).toYRot()));
        boolean straight =
                CargoEngine.straight(
                        store.getLevel()
                                .getBlockState(
                                        store.getBlockPos()
                                                .below()
                                                .relative(
                                                        floor.getValue(Engine.BACK).getClockWise(),
                                                        Layout.SPEC.renderColumn()
                                                                - Layout.CENTER)));
        int bays = 4 / store.getBlockState().getValue(Bin.COUNT);
        int start = Engine.cell(floor) % Layout.AREA / Layout.WIDTH / 5;
        // Spread the first layer across the section before stacking the second.
        for (int i = 0; i < store.visibleGroups(); i++) {
            int bay = i % bays, group = i / bays, layer = group / 4;
            int side = (group % 2 == 0 ? 1 : -1);
            int end = (group % 4 == 0 || group % 4 == 3 ? -1 : 1);
            int type = (3 * (bay + start) + group * 2 + layer) % MODELS.length;
            float height = layer == 0 ? 1.18f : HEIGHTS[type];
            pose.pushPose();
            boolean tapered = start + bay == 0 && end < 0 || start + bay == 3 && end > 0;
            pose.translate(
                    side * 1.005,
                    layer * 1.19,
                    bay * 5 + end * (straight ? 1.14 : tapered ? 1.005 : 1.26));
            if (side < 0) {
                pose.mulPose(Axis.YP.rotationDegrees(180));
            }
            pose.scale(1.945f, height, straight ? 1.25f : tapered ? .954f : 1.45f);
            pose.translate(-.5, 0, -.5);
            draw(type, pose, buffers, light, overlay);
            pose.popPose();
            // The first load on each side also packs the narrow recess behind its socket.
            if (group % 4 < 2) {
                pose.pushPose();
                pose.translate(side * .705, layer * 1.19, bay * 5);
                if (side < 0) {
                    pose.mulPose(Axis.YP.rotationDegrees(180));
                }
                pose.scale(1.35f, layer == 0 ? 1.18f : 1.13f, .997f);
                pose.translate(-.5, 0, -.5);
                draw((bay + start + layer) % 2, pose, buffers, light, overlay);
                pose.popPose();
            }
        }
        pose.popPose();
    }
}
