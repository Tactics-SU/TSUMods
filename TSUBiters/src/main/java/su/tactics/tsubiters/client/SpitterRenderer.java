package su.tactics.tsubiters.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import su.tactics.tsubiters.Spitter;
import su.tactics.tsubiters.SpitterTier;
import su.tactics.tsubiters.TSUBiters;

@EventBusSubscriber(modid = TSUBiters.ID, value = Dist.CLIENT)
public final class SpitterRenderer extends MobRenderer<Spitter, SpitterRenderer.Model> {
    private static final ModelLayerLocation LOW = new ModelLayerLocation(TSUBiters.id("spitter"), "low");
    private static final ModelLayerLocation MEDIUM = new ModelLayerLocation(TSUBiters.id("spitter"), "main");
    private static final ModelLayerLocation ULTRA = new ModelLayerLocation(TSUBiters.id("spitter"), "ultra");
    private final SpitterTier tier;
    private final Model[] models;
    private final ResourceLocation[] skins;
    private BigLod.Quality selected = BigLod.Quality.MEDIUM;

    private SpitterRenderer(EntityRendererProvider.Context context, SpitterTier tier) {
        super(context, new Model(context.bakeLayer(MEDIUM)), 0.62F * tier.scale());
        this.tier = tier;
        models = new Model[] {new Model(context.bakeLayer(LOW)), model, new Model(context.bakeLayer(ULTRA))};
        String base = "textures/entity/" + tier.path();
        skins = new ResourceLocation[] {TSUBiters.id(base + "_low.png"), TSUBiters.id(base + "_medium.png"), TSUBiters.id(base + "_ultra.png")};
    }

    @SubscribeEvent
    public static void registerLayer(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(LOW, BbSpitterLowLayer::create);
        event.registerLayerDefinition(MEDIUM, BbSpitterMediumLayer::create);
        event.registerLayerDefinition(ULTRA, BbSpitterUltraLayer::create);
    }

    @SubscribeEvent
    public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
        for (SpitterTier tier : SpitterTier.values()) event.registerEntityRenderer(TSUBiters.type(tier), ctx -> new SpitterRenderer(ctx, tier));
        event.registerEntityRenderer(TSUBiters.acidType(), ctx -> new ThrownItemRenderer<>(ctx, 0.58F, false));
    }

    @Override protected void scale(Spitter entity, PoseStack stack, float partialTick) {
        stack.scale(tier.scale(), tier.scale(), tier.scale());
    }

    @Override public ResourceLocation getTextureLocation(Spitter entity) { return skins[selected.ordinal()]; }

    @Override public void render(Spitter entity, float yaw, float partialTick, PoseStack stack, MultiBufferSource buffers, int light) {
        var previous = selected;
        selected = BigGraphics.select(entity, entityRenderDispatcher.distanceToSqr(entity), .75 * tier.scale());
        model = models[selected.ordinal()];
        try {
            super.render(entity, yaw, partialTick, stack, buffers, light);
        } finally {
            selected = previous;
            model = models[previous.ordinal()];
        }
    }

    static final class Model extends HierarchicalModel<Spitter> {
        private final ModelPart mesh;
        private final FactorioSpitterPose pose;
        private final ModelPart[][] legs = new ModelPart[2][6];
        private final ModelPart[][] shins = new ModelPart[2][6];

        Model(ModelPart mesh) {
            this.mesh = mesh;
            pose = new FactorioSpitterPose(mesh);
            ModelPart seg = mesh.getChild("root").getChild("body").getChild("segment_6");
            for (int i = 5; i >= 0; --i) {
                seg = seg.getChild("segment_" + i);
                for (int side = 0; side < 2; side++) {
                    String suffix = (side == 0 ? "l_" : "r_") + i;
                    legs[side][i] = seg.getChild("leg_" + suffix);
                    shins[side][i] = legs[side][i].getChild("shin_" + suffix);
                }
            }
        }

        @Override public ModelPart root() { return mesh; }

        @Override public void setupAnim(Spitter entity, float limbSwing, float swingAmount, float age, float yaw, float pitch) {
            float phase = entity.spitPhase(Mth.clamp(age - entity.tickCount, 0.0F, 1.0F));
            poseAt(phase, limbSwing, swingAmount);
        }

        void poseAt(float phase, float limbSwing, float swingAmount) {
            float amount = phase <= Spitter.RELEASE_TICK ? phase / (Spitter.RELEASE_TICK - 2)
                    : (Spitter.POSE_END_TICK - phase) / (Spitter.POSE_END_TICK - Spitter.RELEASE_TICK);
            amount = Mth.clamp(amount, 0, 1);
            pose.setPose(amount * amount * (3.0F - 2.0F * amount));
            float stride = Math.min(1.0F, swingAmount) * (1.0F - amount);
            for (int side = 0; side < 2; side++) {
                float sign = side == 0 ? 1.0F : -1.0F;
                for (int i = 0; i < 6; i++) {
                    float step = limbSwing * 0.92F - i * 0.8F + side * Mth.PI;
                    float swing = Mth.sin(step) * stride;
                    float lift = Math.max(0, Mth.cos(step)) * stride;
                    legs[side][i].yRot += sign * 0.38F * swing;
                    legs[side][i].zRot -= sign * 0.26F * lift;
                    shins[side][i].zRot -= sign * 0.25F * lift;
                }
            }
        }
    }
}
