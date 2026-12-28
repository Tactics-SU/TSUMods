package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.ldtteam.domumornamentum.block.IMateriallyTexturedBlock;
import com.ldtteam.domumornamentum.client.model.data.MaterialTextureData;
import com.ldtteam.domumornamentum.entity.block.IMateriallyTexturedBlockEntity;
import com.ldtteam.domumornamentum.block.decorative.PanelBlock;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.TreeMap;

/** Only loaded with Domum Ornamentum. Each part is a named material slot, not an extra item. */
final class DomumDecor {
    static StatePos capture(StatePos cell, BlockEntity entity) {
        if (!(entity instanceof IMateriallyTexturedBlockEntity textured)) return cell;
        var data = textured.getTextureData();
        if (data == null || data.isEmpty()) return cell;
        var parts = data.getTexturedComponents();
        return valid(cell.state, parts) ? new DecorCell(cell, parts) : cell;
    }

    static boolean valid(BlockState state, Map<ResourceLocation, Block> parts) {
        if (!(state.getBlock() instanceof IMateriallyTexturedBlock form) || parts.isEmpty() || parts.size() > 16)
            return false;
        int found = 0;
        for (var slot : form.getComponents()) {
            var material = parts.get(slot.getId());
            if (material == null) {
                if (!slot.isOptional()) return false;
                continue;
            }
            if (material != slot.getDefault() && !material.defaultBlockState().is(slot.getValidSkins())) return false;
            found++;
        }
        return found == parts.size();
    }

    static BlockState surface(BlockState state, Map<ResourceLocation, Block> parts) {
        var main = ((IMateriallyTexturedBlock)state.getBlock()).getMainComponent();
        return parts.getOrDefault(main.getId(), main.getDefault()).defaultBlockState();
    }

    static ItemStack stack(DecorCell d) {
        var item = new ItemStack(d.state.getBlock());
        new MaterialTextureData(d.parts).writeToItemStack(item);
        if (d.state.getBlock() instanceof PanelBlock)
            item.set(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY
                    .with(PanelBlock.TYPE, d.state.getValue(PanelBlock.TYPE)));
        return item;
    }

    static String panelType(ItemStack stack) {
        return stack.getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY)
                .properties().getOrDefault("type", "");
    }

    static String id(ItemStack stack) {
        var parts = MaterialTextureData.readFromItemStack(stack).getTexturedComponents();
        var key = new StringBuilder(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        new TreeMap<>(parts).forEach((slot, block) ->
                key.append('|').append(slot).append('=').append(BuiltInRegistries.BLOCK.getKey(block)));
        String type = panelType(stack);
        if (!type.isEmpty()) key.append("|type=").append(type);
        return key.toString();
    }

    static boolean canApply(DecorCell d, BlockEntity entity) {
        return entity instanceof IMateriallyTexturedBlockEntity && valid(d.state, d.parts);
    }

    static void apply(DecorCell d, BlockEntity entity) {
        ((IMateriallyTexturedBlockEntity)entity).updateTextureDataWith(new MaterialTextureData(d.parts));
    }
}
