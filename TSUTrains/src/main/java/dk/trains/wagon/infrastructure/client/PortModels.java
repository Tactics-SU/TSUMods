package dk.trains.wagon.infrastructure.client;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.List;

public final class PortModels {
    public static final PartialModel FLUID_HEAD = part("fluid_head");
    public static final PartialModel HEAD = part("head");
    public static final PartialModel SLEEVE = part("sleeve");
    public static final PartialModel ACTIVE = part("active");

    private static PartialModel part(String name) {
        return PartialModel.of(
                ResourceLocation.fromNamespaceAndPath("tsutrains", "block/cargo_port/" + name));
    }

    public static void init(IEventBus bus) {
        bus.addListener(
                (ModelEvent.ModifyBakingResult event) -> {
                    for (String part : List.of("head", "fluid_head")) {
                        var id =
                                ResourceLocation.fromNamespaceAndPath(
                                        "tsutrains", "block/cargo_port/" + part);
                        event.getModels()
                                .computeIfPresent(
                                        ModelResourceLocation.standalone(id),
                                        (key, model) -> new PaintedHead(model));
                    }
                });
    }

    // Only the wagon's standalone model is tinted. Never mutate shared Create quads.
    private static final class PaintedHead extends BakedModelWrapper<BakedModel> {
        PaintedHead(BakedModel base) {
            super(base);
        }

        @Override
        public List<BakedQuad> getQuads(BlockState s, Direction d, RandomSource r) {
            return originalModel.getQuads(s, d, r).stream().map(PaintedHead::paint).toList();
        }

        @Override
        public List<BakedQuad> getQuads(
                BlockState s, Direction d, RandomSource r, ModelData data, RenderType type) {
            return originalModel.getQuads(s, d, r, data, type).stream()
                    .map(PaintedHead::paint)
                    .toList();
        }

        private static BakedQuad paint(BakedQuad quad) {
            int[] vertices = quad.getVertices().clone();
            for (int i = 0; i < vertices.length; i += vertices.length / 4) {
                // Fade the enamel to bare metal at the joint. Vertex colours are ABGR.
                float y = Float.intBitsToFloat(vertices[i + 1]);
                float weight = Math.clamp((1 - y) * 6, 0, 1);
                int color = vertices[i + 3];
                int red = Math.round((color & 255) * (1 - .79f * weight));
                int green = Math.round(((color >>> 8) & 255) * (1 - .09f * weight));
                vertices[i + 3] = (color & 0xffff0000) | green << 8 | red;
            }
            return new BakedQuad(
                    vertices,
                    quad.getTintIndex(),
                    quad.getDirection(),
                    quad.getSprite(),
                    quad.isShade(),
                    quad.hasAmbientOcclusion());
        }
    }
}
