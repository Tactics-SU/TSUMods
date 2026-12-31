package dk.trains.wagon.infrastructure.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import dk.trains.wagon.infrastructure.Battery;
import dk.trains.wagon.infrastructure.Cargo;
import dk.trains.wagon.infrastructure.Engine;
import dk.trains.wagon.infrastructure.Gauge;
import dk.trains.wagon.infrastructure.Layout;
import dk.trains.wagon.infrastructure.Trains;
import dk.trains.wagon.infrastructure.Vessel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.NeoForgeRenderTypes;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;

public final class GaugeRenderer implements BlockEntityRenderer<Gauge.Meter> {
    public static void init(IEventBus bus) {
        bus.addListener(
                (EntityRenderersEvent.RegisterRenderers e) ->
                        e.registerBlockEntityRenderer(
                                Trains.METER.get(), ctx -> new GaugeRenderer()));
    }

    @Override
    public void render(
            Gauge.Meter meter,
            float partial,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            int overlay) {
        var world = meter.getLevel();
        var pos = meter.getBlockPos();
        if (world.getBlockState(pos.below(2)).getBlock() instanceof Engine e && e.stock.freight()) {
            BinDisplay.render(meter, pose, buffers);
            return;
        }
        var floor = world.getBlockState(pos.below(2));
        if (floor.getBlock() instanceof Engine car && car.stock.battery()) {
            var back = floor.getValue(Engine.BACK);
            int cell = Engine.cell(floor);
            int length = Layout.LENGTH / car.stock.cells();
            int section = cell / Layout.WIDTH / length;
            var target = Battery.position(floor, pos.below(2), car.stock, section);
            if (!(world.getBlockEntity(target) instanceof Battery.Store store)) {
                return;
            }
            var normal =
                    cell % Layout.WIDTH == 0 ? back.getCounterClockWise() : back.getClockWise();
            pose.pushPose();
            pose.translate(.5, .46, .5);
            pose.mulPose(Axis.YP.rotationDegrees(-normal.toYRot()));
            var sprite =
                    Minecraft.getInstance()
                            .getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                            .apply(ResourceLocation.withDefaultNamespace("block/white_concrete"));
            var out =
                    buffers.getBuffer(
                            NeoForgeRenderTypes.getUnlitTranslucent(
                                    InventoryMenu.BLOCK_ATLAS, false));
            for (int i = 0; i < 10; i++) {
                float y = -.92f + i * .187f;
                BinDisplay.panel(pose, out, sprite, -.22f, y, .22f, y + .154f, .414f, 0xff293844);
                float fraction =
                        Math.clamp((float) store.storedEnergy() * 10 / store.capacity() - i, 0, 1);
                if (fraction > 0) {
                    BinDisplay.panel(
                            pose,
                            out,
                            sprite,
                            -.22f,
                            y,
                            .22f,
                            y + .154f * fraction,
                            .418f,
                            0xff58ffcc);
                }
            }
            pose.popPose();
            return;
        }
        if (!(floor.getBlock() instanceof Engine body) || !body.stock.tanker()) {
            return;
        }
        int cell = Engine.cell(floor);
        var back = floor.getValue(Engine.BACK);
        Direction normal =
                cell % Layout.WIDTH == 0 ? back.getCounterClockWise() : back.getClockWise();
        var axis = Engine.origin(floor, pos.below(2)).relative(back.getClockWise(), Layout.CENTER);
        int row = Cargo.tankRow(body.stock, cell / Layout.WIDTH);
        if (!(world.getBlockEntity(axis.relative(back, row).above()) instanceof Vessel.Tank tank)) {
            return;
        }
        var inventory = tank.getTankInventory();
        var fluid = inventory.getFluid();
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.mulPose(Axis.YP.rotationDegrees(-normal.toYRot()));
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        var buffer =
                buffers.getBuffer(
                        NeoForgeRenderTypes.getUnlitTranslucent(InventoryMenu.BLOCK_ATLAS, false));
        var window = Layout.SPEC.sightGlass();
        float w = window.halfWidth();
        var shine = atlas.apply(ResourceLocation.withDefaultNamespace("block/white_concrete"));
        float fill = 0;
        if (!fluid.isEmpty()) {
            var ext = IClientFluidTypeExtensions.of(fluid.getFluid());
            var texture = ext.getStillTexture(fluid);
            if (texture != null) {
                fill = Math.min(1, (float) fluid.getAmount() / inventory.getCapacity());
                int tint = ext.getTintColor(fluid) | 0xff000000;
                // Still water and modded fluids may carry alpha in the sprite itself.
                strip(
                        pose.last(),
                        buffer,
                        shine,
                        0,
                        fill,
                        -w,
                        w,
                        .003f,
                        0xff101b20,
                        LightTexture.FULL_BRIGHT);
                pane(pose.last(), buffer, atlas.apply(texture), shine, 0, fill, w, tint);
            }
        }
        // Split every layer at the meniscus. A full-height translucent face can
        // otherwise write depth ahead of a partially covered fluid facet.
        pane(pose.last(), buffer, shine, shine, fill, 1, w, 0xff101b20);
        pose.popPose();
    }

    private static void pane(
            PoseStack.Pose pose,
            VertexConsumer out,
            TextureAtlasSprite face,
            TextureAtlasSprite shine,
            float low,
            float high,
            float w,
            int tint) {
        if (high <= low) {
            return;
        }
        strip(pose, out, face, low, high, -w, w, .006f, tint, LightTexture.FULL_BRIGHT);
        strip(pose, out, shine, low, high, -w, w, .011f, 0x203fc8ed, LightTexture.FULL_BRIGHT);
        strip(
                pose,
                out,
                shine,
                low,
                high,
                -w + .025f,
                -w + .052f,
                .015f,
                0x84e1ffff,
                LightTexture.FULL_BRIGHT);
    }

    // Ring points on the same facets and angles as the exported steel rim.
    private static final float[][] OUTLINE = outline();

    private static float[][] outline() {
        var glass = Layout.SPEC.sightGlass();
        var profile = Layout.SPEC.tankProfile();
        int n = glass.quarterSteps(), last = n + glass.last() - glass.first();
        float[][] points = new float[last + n + 1][3];
        for (int i = n; i <= last; i++) {
            var p = profile.get(glass.first() + i - n);
            points[i] = new float[] {p.get(0), p.get(1), 1};
        }
        for (int d : new int[] {-1, 1}) {
            int i = d < 0 ? glass.first() : glass.last();
            var a = profile.get(i);
            var b = profile.get(i + d);
            float dx = b.get(0) - a.get(0), dy = b.get(1) - a.get(1);
            for (int k = 1; k <= n; k++) {
                double angle = k * Math.PI / (2 * n);
                float t = (float) (glass.halfWidth() * Math.sin(angle) / Math.hypot(dx, dy));
                points[(d < 0 ? n : last) + d * k] =
                        new float[] {a.get(0) + t * dx, a.get(1) + t * dy, (float) Math.cos(angle)};
            }
        }
        return points;
    }

    private static void strip(
            PoseStack.Pose pose,
            VertexConsumer out,
            TextureAtlasSprite sprite,
            float low,
            float high,
            float left,
            float right,
            float depth,
            int tint,
            int light) {
        float bottom = OUTLINE[0][1], height = OUTLINE[OUTLINE.length - 1][1] - bottom;
        for (int i = 0; i < OUTLINE.length - 1; i++) {
            var a = OUTLINE[i];
            var b = OUTLINE[i + 1];
            float y = Math.max(a[1], bottom + height * low),
                    top = Math.min(b[1], bottom + height * high);
            if (top <= y) {
                continue;
            }
            float slope = (b[0] - a[0]) / (b[1] - a[1]);
            float z = a[0] + (y - a[1]) * slope - 2 + depth, end = z + (top - y) * slope;
            float taper = (b[2] - a[2]) / (b[1] - a[1]);
            float w = a[2] + (y - a[1]) * taper, W = a[2] + (top - a[1]) * taper;
            float u = sprite.getU(.25f), U = sprite.getU(.25f + right - left);
            float v = sprite.getV(1 - (y - bottom) / height),
                    V = sprite.getV(1 - (top - bottom) / height);
            vertex(pose, out, left * w, y, z, u, v, tint, light, slope);
            vertex(pose, out, right * w, y, z, U, v, tint, light, slope);
            vertex(pose, out, right * W, top, end, U, V, tint, light, slope);
            vertex(pose, out, left * W, top, end, u, V, tint, light, slope);
        }
    }

    private static void vertex(
            PoseStack.Pose pose,
            VertexConsumer out,
            float x,
            float y,
            float z,
            float u,
            float v,
            int tint,
            int light,
            float slope) {
        out.addVertex(pose, x, y - 1, z)
                .setColor(tint)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, 0, -slope, 1);
    }
}
