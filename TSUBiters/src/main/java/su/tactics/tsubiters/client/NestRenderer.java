package su.tactics.tsubiters.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import su.tactics.tsubiters.Nest;
import su.tactics.tsubiters.TSUBiters;

@EventBusSubscriber(modid = TSUBiters.ID, value = Dist.CLIENT)
public final class NestRenderer extends EntityRenderer<Nest> {
    private record Layer(ModelPart mesh, FactorioSpawnerPose pose, ResourceLocation texture) {}
    private final Layer[] layers;
    private static ModelLayerLocation key(String family, String level) {
        return new ModelLayerLocation(TSUBiters.id(family + "_nest"), level);
    }

    private static Layer bake(EntityRendererProvider.Context ctx, String family, String level) {
        ModelPart mesh = ctx.bakeLayer(key(family, level));
        return new Layer(mesh, new FactorioSpawnerPose(mesh), TSUBiters.id("textures/block/" + family + "_nest_" + level + ".png"));
    }

    private NestRenderer(EntityRendererProvider.Context ctx, String family) {
        super(ctx);
        layers = new Layer[] {bake(ctx, family, "low"), bake(ctx, family, "medium"), bake(ctx, family, "ultra")};
    }

    @SubscribeEvent public static void registerLayer(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(key("biter", "low"), BbNestBiterLowLayer::create);
        event.registerLayerDefinition(key("biter", "medium"), BbNestBiterMediumLayer::create);
        event.registerLayerDefinition(key("biter", "ultra"), BbNestBiterUltraLayer::create);
        event.registerLayerDefinition(key("spitter", "low"), BbNestSpitterLowLayer::create);
        event.registerLayerDefinition(key("spitter", "medium"), BbNestSpitterMediumLayer::create);
        event.registerLayerDefinition(key("spitter", "ultra"), BbNestSpitterUltraLayer::create);
    }

    @SubscribeEvent public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(TSUBiters.nestType(false), ctx -> new NestRenderer(ctx, "biter"));
        event.registerEntityRenderer(TSUBiters.nestType(true), ctx -> new NestRenderer(ctx, "spitter"));
    }

    @Override public ResourceLocation getTextureLocation(Nest nest) { return layers[BigLod.Quality.MEDIUM.ordinal()].texture(); }

    @Override public void render(Nest nest, float yaw, float partialTick, PoseStack stack,
                                 MultiBufferSource buffers, int light) {
        if (!nest.isInvisible()) {
            var quality = BigGraphics.select(nest, entityRenderDispatcher.distanceToSqr(nest), 2.5);
            Layer layer = layers[quality.ordinal()];
            // Evaluate absolute time even after a level change. Never restart a pulse on switching.
            layer.pose().setBreathing(nest.level().getGameTime() + (nest.blockPosition().hashCode() & 63) + partialTick,
                    nest.isAlive() ? 1 : 0);
            float collapse = nest.deathTime == 0 ? 1 : Mth.clamp(1 - (nest.deathTime + partialTick) / 20, .04F, 1);
            stack.pushPose();
            try {
                stack.scale(Nest.MODEL_SCALE, Nest.MODEL_SCALE * collapse, Nest.MODEL_SCALE);
                stack.translate(0, 1.505, 0);
                stack.scale(-1, -1, 1);
                layer.mesh().render(stack, buffers.getBuffer(RenderType.entityCutout(layer.texture())), light,
                        LivingEntityRenderer.getOverlayCoords(nest, 0));
            } finally {
                stack.popPose();
            }
        }
        super.render(nest, yaw, partialTick, stack, buffers, light);
    }
}
