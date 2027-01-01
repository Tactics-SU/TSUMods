package dk.blueprint;

import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Последняя область живёт отдельно от активной схемы и каталога того же гаджета. */
final class GadgetCopy {
    static final String PASTE = "pasteLast";
    static final String COPY = "copyAgain";
    private static final String LAST_PASTE = "blueprint_last_paste";

    static boolean prefersPaste(ItemStack tool) {
        return tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getBoolean(LAST_PASTE);
    }

    static void copying(ItemStack tool) {
        CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> tag.remove(LAST_PASTE));
    }

    private static final String RETURN = "blueprint_paste_return";

    static UUID libraryId(ItemStack tool) {
        var saved = tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(RETURN);
        return saved.hasUUID("id") ? saved.getUUID("id") : GadgetNBT.getUUID(tool);
    }

    static boolean direct(ItemStack tool) {
        return tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().contains(RETURN);
    }

    // Отдельная рабочая модель для поворотов. Исходная копия и каталог остаются на своих UUID.
    static boolean paste(ServerPlayer player, ItemStack tool) {
        if (direct(tool)) return false;
        var world = BG2Data.get(player.server.overworld());
        var source = GadgetNBT.getUUID(buffer(tool));
        var cells = world.getCopyPasteList(source, false);
        if (cells == null || cells.isEmpty()) return false;
        if (RailPlan.blocked(cells)) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("bp.railVersion"), false);
            return false;
        }
        var model = TemplateInventory.model(world, source, shape(tool, true));
        if (model == null) return false;
        var working = AreaMask.working(model);
        if (working.isEmpty()) return false;
        var saved = new CompoundTag();
        var id = GadgetNBT.getUUID(tool);
        saved.putUUID("id", id);
        var version = tool.get(BG2DataComponents.COPY_UUID);
        if (version != null) saved.putUUID("version", version);
        saved.putString("name", GadgetNBT.getTemplateName(tool));
        var key = Blueprint.ID + ":paste/" + id;
        var temporary = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        world.addToCopyPaste(temporary, working);
        CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> {
            saved.putBoolean("skip", tag.getBoolean("blueprint_skip_air"));
            tag.remove("blueprint_skip_air");
            tag.put(RETURN, saved);
            tag.putBoolean(LAST_PASTE, true);
        });
        tool.set(BG2DataComponents.GADGET_UUID, temporary);
        GadgetNBT.setCopyUUID(tool);
        GadgetNBT.setTemplateName(tool, "");
        return true;
    }

    static void restore(ItemStack tool) {
        var saved = tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(RETURN);
        if (!saved.hasUUID("id")) return;
        tool.set(BG2DataComponents.GADGET_UUID, saved.getUUID("id"));
        if (saved.hasUUID("version")) tool.set(BG2DataComponents.COPY_UUID, saved.getUUID("version"));
        else GadgetNBT.clearCopyUUID(tool);
        GadgetNBT.setTemplateName(tool, saved.getString("name"));
        GadgetNBT.clearAnchorPos(tool);
        CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> {
            tag.remove(RETURN);
            if (saved.getBoolean("skip")) tag.putBoolean("blueprint_skip_air", true);
        });
    }

    static final String SOURCE = "local_copy";
    private static final String SHAPE = "blueprint_shape", LAST = "blueprint_last_shape";

    // Signed odd width. Positive follows +X/+Z, negative follows +X/-Z.
    static int shape(ItemStack tool, boolean last) {
        return tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt(last ? LAST : SHAPE);
    }

    static void setShape(ItemStack tool, boolean last, int value) {
        CustomData.update(DataComponents.CUSTOM_DATA,
                tool, t -> {
                    if (value == 0) t.remove(last ? LAST : SHAPE);
                    else t.putInt(last ? LAST : SHAPE, value);
                });
    }

    // На каждый гаджет приходится один постоянный слот в данных мира BG2.
    // Временный предмет не попадает в инвентарь. UUID и имя активной схемы не меняются.
    static ItemStack buffer(ItemStack tool) {
        var key = Blueprint.ID + ":copy/" + GadgetNBT.getUUID(tool);
        var buffer = new ItemStack(Registration.CopyPaste_Gadget.get());
        buffer.set(BG2DataComponents.GADGET_UUID, UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)));
        GadgetNBT.setCopyStartPos(buffer, GadgetNBT.getCopyStartPos(tool));
        GadgetNBT.setCopyEndPos(buffer, GadgetNBT.getCopyEndPos(tool));
        return buffer;
    }
}
