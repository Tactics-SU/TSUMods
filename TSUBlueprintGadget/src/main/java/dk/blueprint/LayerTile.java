package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;

/** Плоская плитка плана. Выбор изображения не зависит от масштаба или числа ячеек. */
record LayerTile(TextureAtlasSprite sprite, int color) {
    // Both flat views share the same atlas and lifetime, including on resource reload.
    static final class Palette {
        private final java.util.IdentityHashMap<BlockState, LayerTile> tiles = new java.util.IdentityHashMap<>();
        private final LayerTile[] markers = new LayerTile[2];

        LayerTile get(BlockState state, boolean fill, boolean occupied) {
            if (!fill) return tiles.computeIfAbsent(state, LayerTile::resolve);
            int index = occupied ? 1 : 0;
            if (markers[index] == null) markers[index] = new LayerTile(FillMarker.model(occupied).getParticleIcon(ModelData.EMPTY), 0xffffffff);
            return markers[index];
        }
    }

    static BlockState material(StatePos cell) {
        if (cell instanceof DecorCell decor && !decor.first.isAir()) return decor.first;
        return cell.state;
    }

    static LayerTile resolve(BlockState state) {
        var mc = Minecraft.getInstance();
        if (state.is(net.minecraft.world.level.block.Blocks.WATER))
            return new LayerTile(mc.getTextureAtlas(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS)
                    .apply(net.minecraft.resources.ResourceLocation.withDefaultNamespace("block/water_still")), 0xff438bdb);
        var model = mc.getBlockRenderer().getBlockModel(state);
        var fallback = model.getParticleIcon(ModelData.EMPTY);
        try {
            var random = RandomSource.create(42L);
            var top = model.getQuads(state, Direction.UP, random, ModelData.EMPTY, null);
            if (!top.isEmpty()) return face(state, top.getFirst());

            // Ступени, плиты и растения могут иметь только грани без проверки соседей.
            random.setSeed(42L);
            var faces = model.getQuads(state, null, random, ModelData.EMPTY, null);
            for (var quad : faces)
                if (quad.getDirection() == Direction.UP) return face(state, quad);
            if (!faces.isEmpty()) return face(state, faces.getFirst());
        } catch (RuntimeException ignored) {
            // Некоторые модели модов требуют данных размещённого блока.
        }
        return new LayerTile(fallback, 0xffffffff);
    }

    private static LayerTile face(BlockState state, BakedQuad quad) {
        int tint = 0xffffffff;
        if (quad.isTinted()) {
            var mc = Minecraft.getInstance();
            tint = mc.getBlockColors().getColor(state, mc.level,
                    mc.player == null ? null : mc.player.blockPosition(), quad.getTintIndex());
        }
        return new LayerTile(quad.getSprite(), tint | 0xff000000);
    }

    void draw(VertexConsumer vertices, Matrix4f matrix, int x, int y, int right, int bottom, int shade) {
        int tint = net.minecraft.util.FastColor.ARGB32.multiply(color, shade);
        vertices.addVertex(matrix, x, y, 0).setColor(tint).setUv(sprite.getU0(), sprite.getV0()).setLight(15728880);
        vertices.addVertex(matrix, x, bottom, 0).setColor(tint).setUv(sprite.getU0(), sprite.getV1()).setLight(15728880);
        vertices.addVertex(matrix, right, bottom, 0).setColor(tint).setUv(sprite.getU1(), sprite.getV1()).setLight(15728880);
        vertices.addVertex(matrix, right, y, 0).setColor(tint).setUv(sprite.getU1(), sprite.getV0()).setLight(15728880);
    }
}
