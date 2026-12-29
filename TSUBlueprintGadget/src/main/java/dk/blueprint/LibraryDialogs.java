package dk.blueprint;

import static dk.blueprint.UiFrame.tr;

import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

import org.lwjgl.opengl.GL11;

import java.util.function.Consumer;

/**
 * Окна подтверждения. Сначала убираем области клика фонового экрана, затем регистрируем только
 * действия текущего окна.
 */
final class LibraryDialogs {

    private final UiFrame ui;
    private final Font font;
    private final Consumer<String> action;
    private final Consumer<String> open;
    private final Runnable cancel;
    private int left, center;

    LibraryDialogs(UiFrame ui, Consumer<String> action, Consumer<String> open, Runnable cancel) {
        this.ui = ui;
        this.font = ui.font;
        this.action = action;
        this.open = open;
        this.cancel = cancel;
    }

    void draw(
            GuiGraphics g,
            float delta,
            String dialog,
            CompoundTag row,
            boolean handheld,
            String code,
            boolean localLoot,
            EditBox input, String conflictName, String destination) {
        g.flush();
        // Без очистки глубины увеличенная модель может перекрывать кнопки.
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        ui.clear();
        int width = g.guiWidth(), height = g.guiHeight();
        left = width / 2 - 106;
        center = height / 2;
        boolean folder = row.getBoolean("folder");
        boolean exchange = dialog.equals("context") && handheld;
        String name = row.getString("name");
        g.fill(0, 0, width, height, 0xbb07111a);
        g.fill(left - 4, center - 48, left + 216, center + (exchange ? 60 : 48), 0xff182430);
        line(g, dialog.equals("context") ? name : tr(dialog), -40, 0xffffffff);
        switch (dialog) {
            case "context" -> context(g, folder, exchange);
            case "saveFilter" -> {
                wide(g, -22, "variant", () -> action.accept("variant"));
                wide(g, -3, "overwrite", () -> open.accept("overwrite"));
            }
            case "exitDraft", "discard" -> {
                line(g, tr("discardHint"), -10, 0xffffce7e);
                command(g, 0, 20, "discardYes", dialog);
                ui.button(g, left + 107, center + 20, 105, tr("keepEditing"), cancel, true);
                return;
            }
            case "overwrite" -> {
                line(g, name, -23, 0xffffce7e);
                line(g, tr("permanent"), -6, 0xffff9877);
                command(g, 0, 20, "replace", "overwrite");
            }
            case "share" -> {
                line(
                        g,
                        Component.translatable("bp.length", code.length()).getString(),
                        -21,
                        0xffffce7e);
                line(g, tr(localLoot ? "localLoot" : code.startsWith(FolderCode.PREFIX) ? "longCode" : code.length() <= 256 ? "shortCode" : "longCode"),
                        -3, localLoot ? 0xffffce7e : 0xffa4c6de);
                command(g, 0, 20, "copyCode", "copyCode");
            }
            case "export" -> {
                line(g, name, -21, 0xffffce7e);
                line(
                        g,
                        tr(Minecraft.getInstance().player.isCreative() ? "free" : "paper"),
                        -3,
                        0xffa4c6de);
                command(g, 0, 20, "export", "export");
            }
            case "conflict" -> {
                command(g, 0, 20, "loadAs", "loadAs");
                line(g, destination + " › " + conflictName, -24, 0xffffd074);
                ui.button(g, left, center - 7, 105, tr("duplicate"),
                        () -> action.accept("duplicate"), true);
                ui.button(g, left + 107, center - 7, 105, tr("replace") + "…",
                        () -> open.accept("confirmReplace"));
            }
            case "confirmReplace" -> {
                line(g, conflictName, -23, 0xffffd074);
                line(g, tr("permanent"), -6, 0xffff948b);
                command(g, 0, 20, "replace", "replace");
            }
            case "confirm" -> {
                line(g, name, -23, 0xffffce7e);
                wide(g, -6, "delete", () -> action.accept("delete"));
            }
            default -> nameEntry(g, delta, input);
        }
        if (exchange) wide(g, 39, "cancel", cancel);
        else ui.button(g, left + 107, center + 20, 105, tr("cancel"), cancel);
    }

    private void nameEntry(GuiGraphics g, float delta, EditBox input) {
        input.render(g, ui.mouseX, ui.mouseY, delta);
        if (Catalog.valid(input.getValue().strip())) {
            ui.button(g, left, center + 20, 105, "OK", () -> action.accept("confirmName"));
        } else {
            line(g, tr("nameRequired"), 10, 0xffffce7e);
            g.fill(left, center + 20, left + 105, center + 36, 0xff25303b);
            g.drawCenteredString(font, "OK", left + 52, center + 24, 0xff8493a3);
        }
    }

    private void context(GuiGraphics g, boolean folder, boolean exchange) {
        command(g, 0, -22, "rename", "rename");
        ui.hint(left, center - 22, 105, tr("rename") + " · F2");
        command(g, 1, -22, "moveTo", "move");
        if (!folder) command(g, 0, -4, "star", "star");
        ui.button(g, left + 107, center - 4, 105, tr("delete"), () -> open.accept("confirm"));
        ui.hint(left + 107, center - 4, 105, tr("delete") + " · Delete");
        if (exchange && folder) wide(g, 20, "shareFolder", () -> action.accept("shareFolder"));
        else if (exchange) {
            ui.button(g, left, center + 20, 105, tr("export"), () -> open.accept("export"));
            command(g, 1, 20, "share", "share");
        }
    }

    private void line(GuiGraphics g, String text, int y, int color) {
        g.drawCenteredString(font, ui.fit(text, 208), left + 106, center + y, color);
        if (font.width(text) > 208) ui.hint(left, center + y, 212, text);
    }

    private void command(GuiGraphics g, int column, int y, String label, String operation) {
        ui.button(
                g, left + 107 * column, center + y, 105, tr(label), () -> action.accept(operation));
    }

    private void wide(GuiGraphics g, int y, String label, Runnable click) {
        ui.button(g, left, center + y, 212, tr(label), click);
    }
}
