package dk.trains.wagon.infrastructure.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import dk.trains.wagon.infrastructure.Bin;
import dk.trains.wagon.infrastructure.Cargo;
import dk.trains.wagon.infrastructure.Engine;
import dk.trains.wagon.infrastructure.Gauge;
import dk.trains.wagon.infrastructure.Layout;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.neoforge.client.NeoForgeRenderTypes;

final class BinDisplay {
    static void render(Gauge.Meter meter, PoseStack pose, MultiBufferSource buffers) {
        var world = meter.getLevel();
        var floor = meter.getBlockPos().below(3);
        var body = world.getBlockState(floor);
        if (!(body.getBlock() instanceof Engine engine) || !engine.stock.freight()) {
            return;
        }
        var back = body.getValue(Engine.BACK);
        int cell = Engine.cell(body);
        var normal = cell % Layout.WIDTH == 0 ? back.getCounterClockWise() : back.getClockWise();
        int section = cell / Layout.WIDTH / (Layout.LENGTH / engine.stock.bins());
        if (!(world.getBlockEntity(Bin.position(body, floor, engine.stock, section))
                instanceof Bin.Store store)) {
            return;
        }
        var stack = store.load.getStackInSlot(0);
        var mc = Minecraft.getInstance();
        boolean count = Cargo.showsCount(engine.stock, cell / Layout.WIDTH, cell % Layout.WIDTH);
        float w = count ? .63f : .25f;
        pose.pushPose();
        pose.translate(.5, .41, .5);
        pose.mulPose(Axis.YP.rotationDegrees(-normal.toYRot()));
        pose.translate(0, 0, .38);
        var sprite =
                mc.getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                        .apply(ResourceLocation.withDefaultNamespace("block/white_concrete"));
        var out =
                buffers.getBuffer(
                        NeoForgeRenderTypes.getUnlitTranslucent(InventoryMenu.BLOCK_ATLAS, false));
        for (int side : new int[] {-1, 1}) {
            pose.pushPose();
            pose.translate(side * w, 0, -.045);
            pose.mulPose(Axis.YP.rotationDegrees(90 * side));
            panel(pose, out, sprite, -.045f, -.25f, .045f, .25f, 0, 0xff1a282d);
            pose.popPose();
            pose.pushPose();
            pose.translate(0, side * .25, -.045);
            pose.mulPose(Axis.XP.rotationDegrees(-90 * side));
            panel(pose, out, sprite, -w, -.045f, w, .045f, 0, side > 0 ? 0xff45595c : 0xff152129);
            pose.popPose();
        }
        panel(pose, out, sprite, -w, -.25f, w, .25f, 0, 0xff121b20);
        panel(pose, out, sprite, -w + .018f, -.21f, w - .018f, .23f, .003f, 0xff516570);
        panel(pose, out, sprite, -w + .046f, -.18f, w - .046f, .19f, .006f, 0xff0a171f);
        if (count) {
            panel(pose, out, sprite, -.206f, -.155f, -.19f, .165f, .008f, 0xff49626c);
        }
        if (!stack.isEmpty()) {
            pose.pushPose();
            // Keep the GUI item almost flush with the .006 face, including 3D block models.
            pose.translate(count ? -.393 : 0, .005, .009);
            pose.scale(.34f, .34f, .003f);
            // Light flat sprites consistently on the two opposite sides.
            if (!mc.getItemRenderer().getModel(stack, world, null, 0).usesBlockLight()) {
                pose.last().normal().rotationX(-(float) Math.PI / 2);
            }
            mc.getItemRenderer()
                    .renderStatic(
                            stack.copyWithCount(1),
                            ItemDisplayContext.GUI,
                            LightTexture.FULL_BRIGHT,
                            OverlayTexture.NO_OVERLAY,
                            pose,
                            buffers,
                            world,
                            0);
            pose.popPose();
        }
        if (count) {
            String text = Integer.toString(stack.getCount());
            pose.translate(.19, .084, .009);
            float scale = Math.min(.020f, .74f / Math.max(1, mc.font.width(text)));
            pose.scale(scale, -scale, scale);
            mc.font.drawInBatch(
                    text,
                    -mc.font.width(text) / 2f,
                    0,
                    stack.isEmpty() ? 0xff889c9e : 0xffffe7ae,
                    false,
                    pose.last().pose(),
                    buffers,
                    Font.DisplayMode.NORMAL,
                    0,
                    LightTexture.FULL_BRIGHT);
        }
        pose.popPose();
    }

    static void panel(
            PoseStack pose,
            VertexConsumer out,
            TextureAtlasSprite s,
            float left,
            float bottom,
            float right,
            float top,
            float z,
            int color) {
        vertex(pose, out, left, bottom, z, s.getU0(), s.getV1(), color);
        vertex(pose, out, right, bottom, z, s.getU1(), s.getV1(), color);
        vertex(pose, out, right, top, z, s.getU1(), s.getV0(), color);
        vertex(pose, out, left, top, z, s.getU0(), s.getV0(), color);
    }

    private static void vertex(
            PoseStack pose,
            VertexConsumer out,
            float x,
            float y,
            float z,
            float u,
            float v,
            int color) {
        out.addVertex(pose.last(), x, y, z)
                .setColor(color)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose.last(), 0, 0, 1);
    }
}
