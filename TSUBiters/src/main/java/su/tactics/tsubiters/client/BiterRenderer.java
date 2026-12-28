package su.tactics.tsubiters.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import su.tactics.tsubiters.Biter;
import su.tactics.tsubiters.BiterTier;
import su.tactics.tsubiters.TSUBiters;

@EventBusSubscriber(modid = TSUBiters.ID, value = Dist.CLIENT)
public final class BiterRenderer extends MobRenderer<Biter, SculptedBiterModel> {
    private final BiterTier tier;
    private final ResourceLocation texture;
    private static final ModelLayerLocation LOW = new ModelLayerLocation(TSUBiters.id("biter"), "low");
    private static final ModelLayerLocation ULTRA = new ModelLayerLocation(TSUBiters.id("biter"), "ultra");
    private final SculptedBiterModel[] models;
    private final ResourceLocation[] skins;
    private BigLod.Quality selected = BigLod.Quality.MEDIUM;

    private BiterRenderer(EntityRendererProvider.Context context, BiterTier tier) {
        super(context, new SculptedBiterModel(context.bakeLayer(layer(tier)), tier), 0.8F * tier.scale());
        this.tier = tier;
        texture = TSUBiters.id("textures/entity/" + tier.path() + ".png");
        models = tier != BiterTier.BIG ? null : new SculptedBiterModel[] {
                new SculptedBiterModel(context.bakeLayer(LOW), tier), model,
                new SculptedBiterModel(context.bakeLayer(ULTRA), tier)};
        skins = tier != BiterTier.BIG ? null : new ResourceLocation[] {TSUBiters.id("textures/entity/big_low.png"),
                TSUBiters.id("textures/entity/big_medium.png"), TSUBiters.id("textures/entity/big_ultra.png")};
    }

    private static ModelLayerLocation layer(BiterTier tier) {
        return new ModelLayerLocation(TSUBiters.id(tier.path()), "main");
    }

    @SubscribeEvent
    public static void registerLayer(EntityRenderersEvent.RegisterLayerDefinitions event) {
        for (BiterTier tier : BiterTier.values()) {
            if (tier == BiterTier.BIG) event.registerLayerDefinition(layer(tier), BbBigMediumLayer::create);
            else event.registerLayerDefinition(layer(tier), BbBiterLayer::create);
        }
        event.registerLayerDefinition(LOW, BbBigLowLayer::create);
        event.registerLayerDefinition(ULTRA, BbBigUltraLayer::create);
    }

    @SubscribeEvent
    public static void registerRenderer(EntityRenderersEvent.RegisterRenderers event) {
        for (BiterTier tier : BiterTier.values()) event.registerEntityRenderer(TSUBiters.type(tier), ctx -> new BiterRenderer(ctx, tier));
    }

    @Override
    protected void scale(Biter biter, PoseStack stack, float partialTick) {
        applyVisualScale(stack, tier);
    }

    static void applyVisualScale(PoseStack stack, BiterTier tier) {
        float scale = tier.scale();
        switch (tier) {
            case SMALL -> stack.scale(0.89F * scale, 0.92F * scale, 0.83F * scale);
            case MEDIUM -> stack.scale(0.96F * scale, 0.98F * scale, 0.94F * scale);
            case BIG -> stack.scale(scale, scale, scale);
            case BEHEMOTH -> stack.scale(1.02F * scale, 0.99F * scale, scale);
        }
    }

    @Override
    public void render(Biter biter, float yaw, float partialTick, PoseStack stack, MultiBufferSource buffers, int light) {
        if (models == null) {
            super.render(biter, yaw, partialTick, stack, buffers, light);
            return;
        }
        var previous = selected;
        selected = BigGraphics.select(biter, entityRenderDispatcher.distanceToSqr(biter), 1);
        model = models[selected.ordinal()];
        try {
            super.render(biter, yaw, partialTick, stack, buffers, light);
        } finally {
            selected = previous;
            model = models[previous.ordinal()];
        }
    }

    @Override
    public ResourceLocation getTextureLocation(Biter biter) {
        return skins == null ? texture : skins[selected.ordinal()];
    }
}
