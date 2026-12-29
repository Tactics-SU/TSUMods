package dk.blueprint;

import static dk.blueprint.UiFrame.tr;

import com.direwolf20.buildinggadgets2.setup.Registration;

import dk.blueprint.UiFrame.Region;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.function.Consumer;

/** Выбор источника импорта. Показывает предметы из серверного снимка и поле для кода. */
final class TemplatePanel {
    private final ItemStack copyIcon = new ItemStack(Registration.CopyPaste_Gadget.get());
    private final ItemStack blueprintIcon =
            new ItemStack(
                    BuiltInRegistries.ITEM.get(
                            ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));

    static String label(String name) {
        return Catalog.valid(name) ? name : tr("unnamed");
    }

    private final UiFrame ui;
    private final Font font;
    private final ListTag templates;
    private final Runnable back, paste;
    private final Consumer<CompoundTag> choose;
    final ItemStack templateIcon = new ItemStack(Registration.Template.get());
    private int maxScroll, templateScroll;

    TemplatePanel(
            UiFrame ui, ListTag rows, Runnable back, Runnable paste, Consumer<CompoundTag> choose) {
        this.ui = ui;
        this.font = ui.font;
        this.templates = rows;
        this.back = back;
        this.paste = paste;
        this.choose = choose;
    }

    void scroll(double dy) {
        templateScroll = Math.clamp(templateScroll - (int) (dy * 22), 0, maxScroll);
    }

    void reset() {
        templateScroll = 0;
    }

    void draw(
            GuiGraphics g,
            float delta,
            EditBox codeField,
            int panelLeft,
            int panelTop,
            int previewLeft,
            int panelBottom,
            String folder,
            boolean fromCode,
            String templateId, FolderPanel bundle, Runnable save) {

        g.fill(panelLeft, panelTop, previewLeft, panelTop + 26, 0xff1f3547);
        g.fill(panelLeft, panelTop + 25, previewLeft, panelTop + 26, 0xff38566d);
        ui.tab(g, panelLeft + 4, panelTop + 4, previewLeft - panelLeft - 8,
                "‹ " + tr("library"), PanelIcon.FOLDER, false, back);
        int w = Math.min(previewLeft - panelLeft - 40, font.width(tr("paste")) + 10);
        g.fill(panelLeft + 4, panelTop + 29, previewLeft - w - 7, panelTop + 47, 0xff0f1d29);
        g.renderOutline(panelLeft + 4, panelTop + 29, previewLeft - panelLeft - w - 11, 18,
                codeField.isFocused() ? 0xff75d6ff : 0xff496278);
        codeField.setWidth(previewLeft - panelLeft - w - 17);
        codeField.render(g, ui.mouseX, ui.mouseY, delta);
        ui.button(g, previewLeft - w - 3, panelTop + 30, w, tr("paste"), paste);
        if (ui.mouseX >= panelLeft + 3
                && ui.mouseX < previewLeft - w - 4
                && ui.mouseY >= panelTop + 30
                && ui.mouseY < panelTop + 46) ui.tip = tr("codeTip");

        String label = Component.translatable("bp.destination", folder).getString();
        g.drawString(
                font,
                ui.fit(folder.equals(tr("rootFolder")) ? folder : label, previewLeft - panelLeft - 8),
                panelLeft + 4,
                panelTop + 48,
                0xffffce7e);
        if (ui.mouseX >= panelLeft
                && ui.mouseX < previewLeft
                && ui.mouseY >= panelTop + 46
                && ui.mouseY < panelTop + 60) ui.tip = label;
        if (bundle != null) {
            bundle.draw(ui, g, panelLeft, panelTop + 61, previewLeft, panelBottom, save);
            return;
        }
        if (fromCode) {
            g.fill(panelLeft + 4, panelTop + 46, previewLeft - w - 7, panelTop + 47, 0xff83dbff);
            if (templates.isEmpty()) return;
        }
        if (templates.isEmpty()) {
            int lineY = panelTop + 68;
            for (var line : ui.wrap(tr("empty"), previewLeft - panelLeft - 10, 8)) {
                g.drawString(font, line, panelLeft + 5, lineY, 0xffdcecf6);
                lineY += 11;
            }
            return;
        }
        int start = panelTop + 63, end = panelBottom - 3, rowY = start - templateScroll;
        g.enableScissor(panelLeft, start, previewLeft, end);
        for (Tag t : templates) {
            var row = (CompoundTag) t;
            int slot = row.getInt("slot");
            String position =
                    slot == Inventory.SLOT_OFFHAND
                            ? tr("offhand")
                            : Component.translatable("bp.slot", slot + 1).getString();
            String device = row.getString("device");
            if (GadgetCopy.SOURCE.equals(device)) position = tr("thisGadget");
            else if (!device.isEmpty()) position += " · " + tr(device);
            String name = GadgetCopy.SOURCE.equals(device) ? tr("lastCopy") : label(row.getString("name"));
            var lines = ui.wrap(name, previewLeft - panelLeft - 29, 2);
            int h = 17 + 10 * lines.size();
            if (rowY + h > start && rowY < end) {
                var region =
                        new Region(
                                panelLeft + 2,
                                Math.max(rowY, start),
                                previewLeft - panelLeft - 4,
                                Math.min(end, rowY + h) - Math.max(rowY, start),
                                () -> choose.accept(row),
                                () -> {});
                ui.control(region);
                boolean hover = region.hit(ui.mouseX, ui.mouseY);
                if (hover) ui.tip = name + " · " + position;
                if (hover || templateId.equals(row.getString("id")))
                    g.fill(
                            panelLeft + 2,
                            rowY,
                            previewLeft - 2,
                            rowY + h - 1,
                            hover ? 0xff365069 : 0xff1d5876);
                g.renderItem(
                        switch (device) {
                            case "copy" -> copyIcon;
                            case "blueprint", GadgetCopy.SOURCE -> blueprintIcon;
                            default -> templateIcon;
                        },
                        panelLeft + 4,
                        rowY + (h - 16) / 2);
                for (int i = 0; i < lines.size(); i++)
                    g.drawString(font, lines.get(i), panelLeft + 23, rowY + 3 + 10 * i, 0xfff0f7ff);
                g.drawString(
                        font,
                        ui.fit(position, previewLeft - panelLeft - 29),
                        panelLeft + 23,
                        rowY + h - 13,
                        0xffa4c6de);
            }
            rowY += h;
        }
        g.disableScissor();
        maxScroll = Math.max(0, rowY + templateScroll - end);
        templateScroll = Math.min(templateScroll, maxScroll);
    }
}
