package dk.blueprint;

import static dk.blueprint.UiFrame.tr;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Центральная панель. Переключение камеры и сетки не меняет состав рабочей копии. */
final class PreviewPanel {

    interface Events {
        void work();

        void editArea();

        void cancelMove();

        void loadAs();

        void saveFilter();

        void showTemplates(boolean show);
    }

    private final Events events;
    private final UiFrame ui;
    private final Font font;
    private final PreviewSelection selection;
    private final ModelView camera;
    private final LayerView layers;
    private boolean expandedLegend;

    PreviewPanel(UiFrame ui, PreviewSelection selection, Events events) {
        this.ui = ui;
        this.font = ui.font;
        this.selection = selection;
        this.events = events;
        camera = new ModelView(ui, selection);
        layers = new LayerView(ui, selection);
    }

    void reset() {
        camera.reset();
        layers.reset();
    }

    int layer() { return layers.layer(); }
    void layer(int y) { layers.layer(y); }

    void closeLayers() {
        layers.close();
    }

    void drag(int key, double dx, double dy) {
        if (layers.active()) layers.pan(dx, dy);
        else camera.drag(key, dx, dy);
    }

    void zoom(double cursorX, double cursorY, double dy, int previewLeft, int previewRight) {
        if (layers.active()) layers.zoom(cursorX, cursorY, dy, previewLeft, previewRight);
        else camera.zoom(dy);
    }

    private void transformButton(GuiGraphics g, int x, int y, String label, String hint, BlueprintTransform step) {
        PanelIcon icon = step == BlueprintTransform.X ? PanelIcon.MIRROR_X
                : step == BlueprintTransform.Z ? PanelIcon.MIRROR_Z : null;
        ui.tab(g, x, y, 28, label, icon, false, () ->
                selection.transform(step, net.minecraft.client.Minecraft.getInstance().player));
        ui.hint(x, y, 28, tr(hint));
    }

    void draw(GuiGraphics g, int previewLeft, int previewRight, int panelTop, int panelBottom,
            boolean excavate, boolean editable, boolean folderPreview) {
        if (!selection.loaded()) return;
        if (editable) {
            int width = font.width(tr("area")) + 12;
            ui.button(g, previewLeft + 4, panelBottom - 42, width, tr("area"), events::editArea);
            ui.hint(previewLeft + 4, panelBottom - 42, width, tr("areaHint"));
        }
        if (selection.empty()) return;
        int y = panelTop + 29;
        int x = previewLeft + 4;
        ui.tab(g, x, y, 35, "3D", PanelIcon.CUBE, !layers.active(), layers::close);
        ui.hint(x, y, 35, tr("cameraHint"));
        int w = Math.min(font.width(tr("layers")) + 22, previewRight - x - 134);
        ui.tab(g, x + 38, y, w, tr("layers"), PanelIcon.LAYERS, layers.active(), () -> {
            if (!layers.active()) layers.openPlan();
            events.work();
        });
        ui.hint(x + 38, y, w, tr("layerHint"));
        int status = x + 42 + w;
        int top = y + 22;
        if (editable) {
            transformButton(g, status, y, "90°", "rotateRight", BlueprintTransform.RIGHT);
            transformButton(g, status + 31, y, "X", "mirrorX", BlueprintTransform.X);
            transformButton(g, status + 61, y, "Z", "mirrorZ", BlueprintTransform.Z);
        }
        // Keep controls on the same row while the splitter moves.
        status = x;
        y = top;
        top += 20;
        if (!selection.focus().isEmpty()) {
            int width = previewRight - previewLeft - 8;
            boolean switchable = selection.canSwitch();
            if (switchable) {
                int first = Math.min(width / 2, font.width(tr("showAll")) + 10);
                String label =
                        selection.restoring()
                                ? tr("includedCells")
                                : tr("omittedCells") + " (" + selection.omittedCount() + ")";
                if (font.width(label) > width - first - 5 && !selection.restoring())
                    label = tr("omitted") + " " + selection.omittedCount();
                ui.button(
                        g,
                        previewLeft + 6 + first,
                        top,
                        width - first - 2,
                        label,
                        () -> selection.focusMaterial(selection.focus(), !selection.restoring()));
                width = first;
            }
            ui.button(
                    g,
                    previewLeft + 4,
                    top,
                    width,
                    tr("showAll"),
                    () -> {
                        selection.focusMaterial("", false);
                    });
            top += 18;
        }
        if (top >= panelBottom - 45) return;
        if (layers.active() && top + 44 < panelBottom - 45) {
            boolean compact = panelBottom - panelTop < 300;
            if (compact) {
                int width = previewRight - previewLeft - 10;
                int toggle = Math.min(width / 2, font.width(tr("legendToggle")) + 20);
                ui.button(g, previewLeft + 5, top, toggle,
                        (expandedLegend ? "− " : "+ ") + tr("legendToggle"), () -> expandedLegend = !expandedLegend);
                g.drawString(font, ui.fit(tr(excavate ? "areaReplace" : "areaNoClear"), width - toggle - 6),
                        previewLeft + toggle + 11, top + 4, 0xff9fe0ff);
                top += 18;
            }
            if (!compact || expandedLegend)
                top += CellLegend.draw(g, ui, previewLeft + 5, top, previewRight - previewLeft - 10, excavate);
        }
        // Тонкая сетка под моделью. Границы и заливка слоёв рисуются отдельно.
        if (!layers.active()) {
            for (int i = previewLeft + 1; i < previewRight; i += 16)
                g.fill(i, top, i + 1, panelBottom - 45, 0xff162534);
            for (int i = top; i < panelBottom - 45; i += 16)
                g.fill(previewLeft, i, previewRight, i + 1, 0xff162534);
            camera.draw(g, top, previewLeft, previewRight, panelBottom, status, y, layers.slice());
        } else layers.draw(g, top, previewLeft, previewRight, panelBottom, status, y, excavate);
        if (!folderPreview) pivot(g, x + (editable ? font.width(tr("area")) + 16 : 0), previewRight, panelBottom - 43);
    }

    private void pivot(GuiGraphics g, int x, int right, int y) {
        String coords = selection.pivot().subtract(selection.min()).toShortString();
        int width = right - x - 5;
        if (selection.movedPivot()) {
            int reset = font.width(tr("pivotReset")) + 8;
            ui.button(g, right - 4 - reset, y, reset, tr("pivotReset"), () -> selection.setPivot(null));
            width -= reset + 3;
        }
        PanelIcon.PIVOT.draw(g, x, y + 3, 0xff75d6ff);
        String label = tr("pivot") + " " + coords;
        String full = label + " · " + tr("pivotKeys");
        String text = font.width(full) <= width - 15 ? full : label;
        if (font.width(text) > width - 15) text = coords;
        g.drawString(font, ui.fit(text, width - 15), x + 15, y + 5, 0xff75d6ff);
        ui.hint(x, y, width, label + "\n" + tr("pivotHint"));
    }
}
