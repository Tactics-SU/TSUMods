package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.Map;

/** Одни данные модели для библиотеки и голограммы, без установки блоков в клиентский мир. */
public final class DecorModels {
    public static boolean needsExplicitModel(StatePos cell) {
        return cell instanceof DecorCell d && (!d.parts.isEmpty() || DecorCell.copycat(cell.state));
    }

    public static ModelData model(StatePos cell, ModelData fallback) {
        if (!(cell instanceof DecorCell d) || !d.lines.isEmpty()) return fallback;
        if (!d.parts.isEmpty()) return Domum.model(d);
        if (DecorCell.framed(d.state)) return Framed.model(d);
        if (DecorCell.copycat(d.state)) return Copycat.model(d);
        return fallback;
    }

    // Вложенные классы загружаются только для установленного мода.
    private static final class Domum {
        static ModelData model(DecorCell d) {
            return ModelData.builder().with(
                    com.ldtteam.domumornamentum.client.model.properties.ModProperties.MATERIAL_TEXTURE_PROPERTY,
                    new com.ldtteam.domumornamentum.client.model.data.MaterialTextureData(d.parts)).build();
        }
    }

    private static final class Framed {
        static ModelData part(BlockState material) {
            var data = new xfacthd.framedblocks.api.model.data.FramedBlockData(
                    FrameDecor.camo(material).getContent(), false);
            return ModelData.builder()
                    .with(xfacthd.framedblocks.api.model.data.FramedBlockData.PROPERTY, data).build();
        }

        static ModelData model(DecorCell d) {
            var first = part(d.first);
            var pair = xfacthd.framedblocks.api.block.blockentity.IFramedDoubleBlockEntity.DATA_ONE;
            return first.derive().with(pair, first)
                    .with(xfacthd.framedblocks.api.block.blockentity.IFramedDoubleBlockEntity.DATA_TWO,
                            part(d.second)).build();
        }
    }

    private static final class Copycat {
        static ModelData model(DecorCell d) {
            return ModelData.builder()
                    .with(com.copycatsplus.copycats.foundation.copycat.model.neoforge.CopycatModelNeoForge
                            .MATERIAL_PROPERTY, d.first)
                    .with(com.copycatsplus.copycats.foundation.copycat.model.neoforge.CopycatModelNeoForge
                            .MATERIALS_PROPERTY, Map.of("material", d.first)).build();
        }
    }
}
