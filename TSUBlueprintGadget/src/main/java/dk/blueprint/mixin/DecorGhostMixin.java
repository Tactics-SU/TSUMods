package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.client.renderer.VBORenderer;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;

import dk.blueprint.DecorModels;
import dk.blueprint.FillCell;
import dk.blueprint.FillMarker;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.data.ModelData;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = VBORenderer.class, remap = false)
abstract class DecorGhostMixin {
    // Copycats can report zero quads without a material. Route them through
    // the model pass instead of the block entity pass in both BG2 filters.
    @ModifyExpressionValue(
            method = {"lambda$generateRender$4", "lambda$generateRender$5"},
            at = @At(value = "INVOKE",
                    target = "Lcom/direwolf20/buildinggadgets2/client/renderer/VBORenderer;isModelRender(Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 2)
    private static boolean useModel(boolean original, StatePos cell) {
        return original || cell instanceof FillCell || DecorModels.needsExplicitModel(cell);
    }

    // Copycats use the single-block render path with explicit material data,
    // just like ModelView. Keep the vertices in BG2's cached ghost buffer.
    @WrapOperation(method = "generateRender", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/ModelBlockRenderer;tesselateBlock(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/client/resources/model/BakedModel;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;JILnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V"))
    private static void draw(ModelBlockRenderer renderer, BlockAndTintGetter world,
            BakedModel model, BlockState state, BlockPos pos, PoseStack pose, VertexConsumer vertices,
            boolean cull, RandomSource random, long seed, int overlay, ModelData data, RenderType layer,
            Operation<Void> original, @Local(index = 12) StatePos cell) {
        if (cell instanceof FillCell marker) {
            FillMarker.draw(marker, pose, vertices, overlay);
        } else if (DecorModels.needsExplicitModel(cell)) {
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(cell.state, pose,
                    ignored -> vertices, 15728880, overlay, DecorModels.model(cell, data), null);
        } else {
            original.call(renderer, world, model, state, pos, pose, vertices, cull, random,
                    seed, overlay, data, layer);
        }
    }

    // Request the same unfiltered quads as the library preview once.
    @ModifyExpressionValue(method = "generateRender", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/resources/model/BakedModel;getRenderTypes(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/util/RandomSource;Lnet/neoforged/neoforge/client/model/data/ModelData;)Lnet/neoforged/neoforge/client/ChunkRenderTypeSet;"))
    private static ChunkRenderTypeSet layers(
            ChunkRenderTypeSet original, @Local(index = 12) StatePos cell) {
        return cell instanceof FillCell || DecorModels.needsExplicitModel(cell)
                ? ChunkRenderTypeSet.of(RenderType.solid())
                : original;
    }

    // BG2 1.3.9 uses EMPTY for both the layer lookup and the baked model.
    @ModifyExpressionValue(
            method = "generateRender",
            at = @At(value = "FIELD",
                    target = "Lnet/neoforged/neoforge/client/model/data/ModelData;EMPTY:Lnet/neoforged/neoforge/client/model/data/ModelData;"),
            require = 2)
    private static ModelData finish(ModelData data, @Local(index = 12) StatePos cell) {
        return DecorModels.model(cell, data);
    }
}
