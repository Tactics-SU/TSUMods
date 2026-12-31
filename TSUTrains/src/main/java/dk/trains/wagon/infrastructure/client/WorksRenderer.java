package dk.trains.wagon.infrastructure.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;

import dk.trains.readout.presentation.internal.client.TrainColors;
import dk.trains.wagon.infrastructure.Livery;
import dk.trains.wagon.infrastructure.Works;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;

import java.util.IdentityHashMap;

final class WorksRenderer implements BlockEntityRenderer<Works.Display> {
    private static PartialModel part(String path) {
        return PartialModel.of(ResourceLocation.fromNamespaceAndPath("tsutrains", "block/" + path));
    }

    private static final PartialModel SOCKET = part("workbench_socket"),
            BOGEY = part("mini_bogey"),
            LEFT = part("series_lower_left"),
            RIGHT = part("series_lower_right"),
            UPPER = part("series_upper");

    static void init() {} // Load partials before models are baked.

    private final IdentityHashMap<BakedModel, PaintModels> doors = new IdentityHashMap<>();
    private final RandomSource random = RandomSource.create(0);

    private void draw(
            PartialModel part,
            Livery paint,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        BakedModel model = part.get();
        if (part != BOGEY && part != SOCKET) {
            model = doors.computeIfAbsent(model, m -> new PaintModels(m, false, false, false));
        }
        var vertices = buffers.getBuffer(RenderType.cutout());
        for (var quad : model.getQuads(null, null, random)) {
            int zone = quad.getTintIndex();
            int rgb = zone < 0 ? 0xffffff : TrainColors.rgb(zone, paint.color(zone));
            vertices.putBulkData(
                    pose.last(),
                    quad,
                    ((rgb >> 16) & 255) / 255f,
                    ((rgb >> 8) & 255) / 255f,
                    (rgb & 255) / 255f,
                    1,
                    light,
                    overlay);
        }
    }

    @Override
    public int getViewDistance() {
        return 40;
    }

    @Override
    public AABB getRenderBoundingBox(Works.Display display) {
        return new AABB(display.getBlockPos()).inflate(1, .6, 1);
    }

    @Override
    public void render(
            Works.Display display,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        if (display.connectionMask() != 0) {
            for (var side : Direction.values()) {
                if (!display.connected(side)) {
                    continue;
                }
                pose.pushPose();
                pose.translate(.5, .5, .5);
                if (side == Direction.DOWN) {
                    pose.mulPose(Axis.XP.rotationDegrees(90));
                } else {
                    pose.mulPose(Axis.YP.rotationDegrees(-side.toYRot()));
                }
                pose.translate(-.5, -.5, -.5);
                draw(SOCKET, Livery.FACTORY, pose, buffers, light, overlay);
                pose.popPose();
            }
        }
        var sample = display.sample();
        if (sample.isEmpty()) {
            return;
        }
        var mc = Minecraft.getInstance();
        pose.pushPose();
        pose.translate(.5, 11.6 / 16, .5);
        pose.mulPose(
                Axis.YP.rotationDegrees(
                        90 - display.getBlockState().getValue(Works.FRONT).toYRot()));
        var paint = Livery.of(sample);
        var rows = Works.stock(sample).profile.doors();
        float scale = 2.625f, unit = scale * .052f; // Matches the OBJ icon exporter.
        for (int side : new int[] {-1, 1}) {
            pose.pushPose();
            pose.translate(-.26, 0, side * 6.5 * unit - .26);
            pose.scale(.52f, .52f, .52f);
            draw(BOGEY, paint, pose, buffers, light, overlay);
            pose.popPose();
        }
        pose.translate(0, .359375, 0);
        for (int row : rows) {
            for (int side : new int[] {-1, 1}) {
                pose.pushPose();
                pose.scale(unit, unit, unit);
                pose.translate(0, -1, row - 9.5);
                if (side > 0) {
                    pose.mulPose(Axis.YP.rotationDegrees(180));
                }
                pose.translate(-2.5, 0, -.5);
                boolean left = rows.contains(row - side);
                draw(left ? LEFT : RIGHT, paint, pose, buffers, light, overlay);
                pose.translate(0, 1, 0);
                draw(UPPER, paint, pose, buffers, light, overlay);
                pose.popPose();
            }
        }
        pose.scale(scale, scale, scale);
        mc.getItemRenderer()
                .renderStatic(
                        sample,
                        ItemDisplayContext.NONE,
                        light,
                        overlay,
                        pose,
                        buffers,
                        display.getLevel(),
                        0);
        pose.popPose();
    }
}
