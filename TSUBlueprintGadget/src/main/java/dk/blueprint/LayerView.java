package dk.blueprint;

import static dk.blueprint.UiFrame.tr;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.InventoryMenu;

import java.util.HashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Точная сетка по оси Y. Пустые уровни доступны для привязки в общем виде. */
final class LayerView {

    private final PreviewSelection selection;
    private final UiFrame ui;
    private final Minecraft minecraft = Minecraft.getInstance();
    private final Font font = minecraft.font;

    LayerView(UiFrame ui, PreviewSelection selection) {
        this.ui = ui;
        this.selection = selection;
    }

    private boolean open;
    private final NavigableMap<Integer, Map<Long, StatePos>> layers = new TreeMap<>();
    private int planeY;
    private boolean remembered;

    void reset() {
        close();
        remembered = false;
        lastScale = 0;
        gridSize = gridPanX = gridPanZ = 0;
    }

    int slice() { return remembered ? layer() : -1; }

    int layer() {
        return (remembered ? planeY : selection.pivot().getY()) - selection.min().getY();
    }

    void layer(int y) {
        planeY = selection.min().getY() + y;
        remembered = true;
        revision = -1;
    }
    private float fitSize;
    private double lastScale;
    private float gridSize, gridCenterY, gridPanX, gridPanZ;

    private long revision = -1;

    boolean active() {
        return open;
    }

    void close() {
        open = false;
        layers.clear();
    }

    void pan(double dx, double dy) {
        gridPanX += dx;
        gridPanZ += dy;
    }

    void zoom(double cursorX, double cursorY, double dy, int previewLeft, int previewRight) {
        float next = Math.clamp(gridSize * (float) Math.pow(1.2, dy), Math.min(6f, fitSize), 48f);
        float ratio = next / gridSize;
        gridPanX =
                (float)
                        ((cursorX - (previewLeft + previewRight) / 2f) * (1 - ratio)
                                + gridPanX * ratio);
        gridPanZ = (float) ((cursorY - gridCenterY) * (1 - ratio) + gridPanZ * ratio);
        gridSize = next;
        if (next <= fitSize) gridPanX = gridPanZ = 0;
    }

    private void indexLayers() {
        revision = selection.revision();
        layers.clear();
        for (var cell : selection.visible()) {
            var pos = cell.pos;
            layers.computeIfAbsent(pos.getY(), ignored -> new HashMap<>()).put(pos.asLong(), cell);
        }
        if (layers.isEmpty()) {
            open = false;
            return;
        }
        if (selection.focus().isEmpty()) {
            planeY = Math.clamp(planeY, selection.min().getY(), selection.max().getY());
        } else if (!layers.containsKey(planeY)) {
            var next = layers.ceilingKey(planeY);
            planeY = next == null ? layers.lastKey() : next;
            gridPanX = gridPanZ = 0;
        }
    }

    void openPlan() {
        open = true;
        if (!remembered) planeY = selection.pivot().getY();
        remembered = true;
        if (gridSize == 0) gridSize = 18;
        indexLayers();
    }

    private void changeLayer(boolean up) {
        if (selection.focus().isEmpty()) {
            planeY = Math.clamp(planeY + (up ? 1 : -1), selection.min().getY(), selection.max().getY());
            return;
        }
        Integer next = up ? layers.higherKey(planeY) : layers.lowerKey(planeY);
        if (next != null) planeY = next;
    }

    // Обходим только видимую часть слоя. Клетка сетки всегда соответствует исходной позиции.
    void draw(GuiGraphics g, int top, int previewLeft, int previewRight, int panelBottom, int statusLeft, int statusY, boolean excavate) {
        if (revision != selection.revision()) indexLayers();
        if (!open) return;
        var min = selection.min();
        var max = selection.max();
        int bottom = panelBottom - 45;
        var layer = layers.getOrDefault(planeY, Map.of());
        gridCenterY = (top + bottom) / 2f;
        int columns = max.getX() - min.getX() + 1, rows = max.getZ() - min.getZ() + 1;
        fitSize =
                Math.clamp(
                        Math.min(
                                (previewRight - previewLeft - 10f) / columns,
                                (bottom - top - 8f) / rows),
                        1f,
                        48f);
        double scale = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
        if (lastScale != 0 && scale != lastScale && gridSize > 0) {
            // A larger GUI can leave only a strip of the previous viewport visible.
            gridSize = fitSize;
            gridPanX = gridPanZ = 0;
        }
        lastScale = scale;
        gridPanX = LayerAxis.clampPan(gridPanX, columns, gridSize);
        gridPanZ = LayerAxis.clampPan(gridPanZ, rows, gridSize);
        var horizontal = LayerAxis.project(previewLeft, previewRight, columns, gridSize, gridPanX);
        var vertical = LayerAxis.project(top, bottom, rows, gridSize, gridPanZ);

        g.enableScissor(previewLeft, top, previewRight, bottom);
        drawTiles(g, horizontal, vertical, layer, min, excavate);
        drawGrid(g, horizontal, vertical);
        g.renderOutline(horizontal.edge(0), vertical.edge(0), horizontal.edge(columns) - horizontal.edge(0),
                vertical.edge(rows) - vertical.edge(0), 0xffe6f4ff);
        if (ui.interactive && ui.mouseX >= previewLeft + 3 && ui.mouseX < previewRight - 3
                && ui.mouseY >= top && ui.mouseY < bottom)
            highlightCell(g, horizontal, vertical, layer, min, excavate);
        var pivot = selection.pivot();
        if (pivot.getY() == planeY)
            UiFrame.pivotMark(g, horizontal.center(pivot.getX() - min.getX()),
                    vertical.center(pivot.getZ() - min.getZ()));
        g.disableScissor();
        drawControls(g, statusLeft, previewRight, statusY, layer.size());
        if (horizontal.clipped() || vertical.clipped())
            viewport(g, previewRight, top, columns, rows, horizontal.first(), vertical.first(),
                    horizontal.last(), vertical.last());
    }

    private void drawTiles(GuiGraphics g, LayerAxis x, LayerAxis z, Map<Long, StatePos> layer, BlockPos min, boolean excavate) {
        g.fill(x.start(), z.start(), x.end(), z.end(), 0xff1d2b38);
        var grid = selection.grid();
        for (int row = z.first(); row <= z.last(); row++)
            for (int col = x.first(); col <= x.last(); col++) {
                int index = col + row * grid.width() + layer() * grid.plane();
                var result = selection.result(index, null);
                CellLegend.mark(g, x.edge(col), z.edge(row), x.edge(col + 1) - x.edge(col),
                        z.edge(row + 1) - z.edge(row), result, excavate);
                if (gridSize >= 10) CellLegend.reason(g, x.edge(col), z.edge(row),
                        x.edge(col + 1) - x.edge(col), selection.reason(index, null));
            }
        g.flush();
        // Один пакет на слой. Кэш живёт один кадр, поэтому не устаревает при смене ресурсов.
        var tiles = new LayerTile.Palette();
        var vertices = g.bufferSource().getBuffer(RenderType.text(InventoryMenu.BLOCK_ATLAS));
        var matrix = g.pose().last().pose();
        for (int row = z.first(); row <= z.last(); row++) {
            int above = z.edge(row), below = z.edge(row + 1);
            for (int col = x.first(); col <= x.last(); col++) {
                var cell = layer.get(BlockPos.asLong(col + min.getX(), planeY, row + min.getZ()));
                if (cell == null) continue;
                // Keep the resulting air / skip visible behind the restoration target.
                int inset = selection.restoring() ? (below - above) * 3 / 5 : 0;
                if (selection.restoring() && below - above < 7) continue;
                var tile = tiles.get(LayerTile.material(cell), cell instanceof FillCell, cell instanceof FillCell f && f.occupied);
                tile.draw(vertices, matrix, x.edge(col), above, x.edge(col + 1) - inset, below - inset,
                        selection.restoring() ? 0xffff9966 : 0xffffffff);
            }
        }
        g.flush();
    }

    private void highlightCell(GuiGraphics g, LayerAxis x, LayerAxis z, Map<Long, StatePos> layer, BlockPos min, boolean excavate) {
        int col = x.cellAt(ui.mouseX), row = z.cellAt(ui.mouseY);
        if (col < 0 || row < 0) return;
        var pos = new BlockPos(col + min.getX(), planeY, row + min.getZ());
        var cell = layer.get(pos.asLong());
        if (cell == null) ui.bindGrid(selection, pos);
        else ui.bindCell(selection, cell);
        var result = selection.result(selection.grid().index(pos, min), null);
        String action = CellLegend.action(result, excavate);
        if (cell == null && result == PreviewSelection.Cell.BLOCK) action = tr("areaIsolated");
        if (ui.tip.isEmpty()) ui.tip = (cell == null ? "" : cell.state.getBlock().getName().getString() + " · ")
                + pos.subtract(min).toShortString();
        var reason = selection.reason(selection.grid().index(pos, min), null);
        ui.tip += "\n" + action + (reason.isEmpty() ? "" : "\n" + tr(reason));

        int left = x.edge(col), right = x.edge(col + 1);
        int above = z.edge(row), below = z.edge(row + 1);
        int w = Math.max(5, right - left), h = Math.max(5, below - above);
        g.renderOutline((left + right - w) / 2, (above + below - h) / 2, w, h, 0xffffca59);
    }

    // Индикатор видимой области строится без повторного обхода большого слоя.
    private void viewport(GuiGraphics g, int right, int top, int columns, int rows,
            int fromX, int fromZ, int toX, int toZ) {
        float scale = 40f / Math.max(columns, rows);
        int w = Math.max(5, Math.round(columns * scale));
        int h = Math.max(5, Math.round(rows * scale));
        int x = right - w - 6, y = top + 3;
        // Не перекрываем ячейку, когда игрок целится под индикатор.
        if (ui.mouseX >= x - 5 && ui.mouseX <= right && ui.mouseY >= top && ui.mouseY <= y + h + 5)
            return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 530);
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xdd101923);
        g.renderOutline(x, y, w, h, 0xff799db4);
        int a = Math.clamp(fromX * w / columns, 0, w - 2);
        int b = Math.clamp(fromZ * h / rows, 0, h - 2);
        int endX = Math.clamp((toX + 1) * w / columns, a + 2, w);
        int endZ = Math.clamp((toZ + 1) * h / rows, b + 2, h);
        g.renderOutline(x + a, y + b, endX - a, endZ - b, 0xff75d6ff);
        g.pose().popPose();
    }

    private void drawControls(
            GuiGraphics g, int x, int right, int y, int count) {
        int fit = Math.min(font.width(tr("fitLayer")) + 8, right - x - 76);
        Runnable reset = () -> {
            gridSize = fitSize;
            gridPanX = gridPanZ = 0;
        };
        if (fit < font.width(tr("fitLayer")) + 4) {
            fit = 18;
            PanelIcon.RESET.button(ui, g, x, y + 1, fit, reset);
        } else ui.button(g, x, y + 1, fit, tr("fitLayer"), reset);
        ui.hint(x, y, fit, tr("panHint"));
        int minus = x + fit + 3;
        ui.button(g, minus, y + 1, 16, "−", () -> changeLayer(false));
        ui.button(g, right - 20, y + 1, 16, "+", () -> changeLayer(true));
        ui.hint(minus, y, 16, tr("layerDown"));
        ui.hint(right - 20, y, 16, tr("layerUp"));
        String height = UiFrame.layerLabel(layer(), selection.grid().height());
        int space = right - minus - 39;
        String status = height + " · " + (selection.restoring() ? "−" : "") + count + " " + tr("blockUnit");
        ui.hint(minus + 17, y, space, status + "\n" + tr("layerHelp"));
        if (font.width(height) > space) height = (layer() + 1) + "/" + selection.grid().height() + " · Y=" + layer();
        g.drawCenteredString(font, font.width(status) <= space ? status : ui.fit(height, space),
                (minus + right - 4) / 2, y + 5, 0xffb2c9dc);
    }

    // Сетка покрывает и воздух. Рисуем только границы строк и столбцов, а не каждую клетку.
    private void drawGrid(GuiGraphics g, LayerAxis horizontal, LayerAxis vertical) {
        int scale = Math.max(1, (int) minecraft.getWindow().getGuiScale());
        int stroke = gridSize >= 6 ? scale : 1;
        // На пределе один физический пиксель одновременно несёт цвет блока и линии.
        int line = gridSize * scale < 2 ? 0x44101923 : 0xff101923;
        var pose = g.pose();
        pose.pushPose();
        pose.scale(1f / scale, 1f / scale, 1);
        for (int x = horizontal.first(); x <= horizontal.last() + 1; x++) {
            int edge = horizontal.edge(x) * scale;
            g.fill(edge - stroke, vertical.start() * scale, edge, vertical.end() * scale, line);
        }
        for (int z = vertical.first(); z <= vertical.last() + 1; z++) {
            int edge = vertical.edge(z) * scale;
            g.fill(horizontal.start() * scale, edge - stroke, horizontal.end() * scale, edge, line);
        }
        pose.popPose();
    }
}
