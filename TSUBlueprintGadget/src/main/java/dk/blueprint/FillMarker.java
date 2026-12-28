package dk.blueprint;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Client-only model. Placement, item costs and saved states keep the real material. */
public final class FillMarker {
    static final ModelResourceLocation ID = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(Blueprint.ID, "block/fill_marker"));

    static final ResourceLocation LINING_ICON = ResourceLocation.fromNamespaceAndPath(
            Blueprint.ID, "textures/block/occupied_marker.png");
    static final ModelResourceLocation OCCUPIED = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(Blueprint.ID, "block/occupied_marker"));

    static BakedModel model(boolean occupied) {
        return Minecraft.getInstance().getModelManager().getModel(occupied ? OCCUPIED : ID);
    }

    public static void draw(FillCell cell, PoseStack pose, VertexConsumer vertices, int overlay) {
        Minecraft.getInstance().getBlockRenderer().getModelRenderer().renderModel(
                pose.last(), vertices, cell.state, model(cell.occupied), 1, 1, 1, 15728880, overlay, ModelData.EMPTY, null);
    }
}
