package dk.blueprint;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import static dk.blueprint.UiFrame.tr;

/** A draft is independent of the preview until Apply. One undo step per stroke. */
final class AreaEditor {
    private final UiFrame ui;
    private final PreviewSelection selection;
    private final AreaMask grid;
    private final java.util.function.BooleanSupplier excavate;
    private final BlockState[] blocks;
    private final LayerTile[] visibleTiles;
    private final boolean[] partialColumns;
    private static final int GRID_TOP = 73;
    private final AreaDraft draft;
    private AreaDraft.Tool tool = AreaDraft.Tool.BRUSH;
    private final List<Block> palette = new ArrayList<>();
    private boolean picking, invalid, rectangle;
    private int page;
    private int left, top, size, bottom, right;
    private double zoom = 1, panX, panY;

    AreaEditor(UiFrame ui, PreviewSelection selection, int layer, java.util.function.BooleanSupplier excavate) {
        this.excavate = excavate;
        this.ui = ui;
        this.selection = selection;
        grid = selection.grid();
        draft = new AreaDraft(grid, selection.area(), selection.fill(), selection.air(), layer);
        draft.setLayer(layer);
        var player = Minecraft.getInstance().player;
        var choices = new LinkedHashSet<Block>();
        choices.add(draft.material());
        choices.add(draft.lining());
        for (int i = 0; i < player.getInventory().getContainerSize(); i++)
            if (player.getInventory().getItem(i).getItem() instanceof BlockItem item)
                choices.add(item.getBlock());
        var original = selection.columns(player);
        for (var c : original) choices.add(c.state.getBlock());
        choices.add(Blocks.COBBLESTONE);
        choices.add(Blocks.STONE);
        choices.add(Blocks.DIRT);
        for (var block : choices) if (FillPlan.allowed(block, player.level())) palette.add(block);
        visibleTiles = new LayerTile[grid.plane()];
        partialColumns = new boolean[grid.plane()];
        blocks = new BlockState[grid.volume()];
        for (var c : original) {
            blocks[grid.index(c.pos, selection.min())] = LayerTile.material(c);
        }
    }

    int layer() { return draft.layer(); }

    void undo() {
        draft.undo();
        invalid = false;
    }

    private int cell(double x, double y) {
        if (size < 1 || x < 8 || x >= right || y < GRID_TOP || y >= bottom) return -1;
        int i = (int) Math.floor((x - left) / size), j = (int) Math.floor((y - top) / size);
        return i < 0 || j < 0 || i >= grid.width() || j >= grid.depth() ? -1 : i + j * grid.width();
    }

    void click(double x, double y, int button) {
        if (picking) {
            search.mouseClicked(x, y, button);
            return;
        }
        if (button != 0 && button != 1) return;
        int id = cell(x, y);
        if (id < 0) return;
        invalid = false;
        draft.begin(id, tool, button == 1, rectangle);
    }

    void release() { draft.release(); }

    void drag(double x, double y, int button, double dx, double dy) {
        if (picking) return;
        if (button == 2) {
            panX += dx;
            panY += dy;
            return;
        }
        draft.drag(cell(x, y));
    }

    void zoom(double x, double y, double dy) {
        if (picking) return;
        if (Screen.hasShiftDown()) {
            draft.setLayer(draft.layer() + (int) Math.signum(dy));
            return;
        }
        double old = zoom;
        zoom = Math.clamp(zoom * Math.pow(1.25, dy), 1, 64);
        double cx = (8 + right) / 2., cy = (GRID_TOP + bottom) / 2.;
        panX = (x - cx) - (x - cx - panX) * zoom / old;
        panY = (y - cy) - (y - cy - panY) * zoom / old;
    }

    boolean changed() {
        return !draft.area().equals(selection.area()) || !draft.air().equals(selection.air())
                || !draft.plan().equals(selection.fill());
    }

    boolean paletteOpen() { return picking; }

    boolean back() {
        if (!picking) return false;
        picking = false;
        ui.clear();
        return true;
    }

    private net.minecraft.client.gui.components.EditBox search;
    private void openPalette() {
        picking = true;
        page = 0;
        var hint = net.minecraft.network.chat.Component.translatable("bp.paletteSearch");
        search = new net.minecraft.client.gui.components.EditBox(ui.font, 0, 0, 192, 16, hint);
        search.setHint(hint);
        search.setResponder(value -> page = 0);
        search.setFocused(true);
        ui.clear();
    }

    boolean typing(char c, int mods) {
        return picking && search.charTyped(c, mods);
    }

    boolean searchKey(int key, int scan, int mods) {
        if (!picking || key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) return false;
        search.keyPressed(key, scan, mods);
        return true;
    }

    private void palette(GuiGraphics g, int width, int height) {
        ui.clear();
        int x = width / 2 - 130;
        int rows = Math.clamp((height - 110) / 24, 1, 5);
        int count = 10 * rows;
        String query = search.getValue().strip().toLowerCase(java.util.Locale.ROOT);
        var choices = palette.stream().filter(b -> b.getName().getString()
                .toLowerCase(java.util.Locale.ROOT).contains(query)).toList();
        int pages = Math.max(1, Math.ceilDiv(choices.size(), count));
        page = Math.min(page, pages - 1);
        int h = 98 + 24 * Math.min(rows, Math.max(1, Math.ceilDiv(palette.size(), 10)));
        int y = (height - h) / 2;
        g.pose().pushPose();
        g.pose().translate(0, 0, 320);
        g.fill(0, 0, width, height, 0xb508111b);
        g.fill(x, y, x + 260, y + h, 0xff162736);
        g.renderOutline(x, y, 260, h, 0xff75d6ff);
        g.drawString(ui.font, tr(tool == AreaDraft.Tool.OCCUPIED ? "liningTitle" : "paletteTitle"), x + 10, y + 9, 0xffeef6fa);
        g.drawString(ui.font, tr("findBlock"), x + 10, y + 29, 0xffaac7dd);
        search.setPosition(x + 58, y + 25);
        search.render(g, ui.mouseX, ui.mouseY, 0);
        var selected = tool == AreaDraft.Tool.OCCUPIED ? draft.lining() : draft.material();
        String label = selected.getName().getString();
        if (choices.isEmpty()) g.drawString(ui.font, tr("emptyList"), x + 11, y + 54, 0xffaac7dd);
        for (int i = 0; i < count && page * count + i < choices.size(); i++) {
            var block = choices.get(page * count + i);
            int a = x + 10 + i % 10 * 24, b = y + 48 + i / 10 * 24;
            ui.tab(g, a, b, 22, "", null, selected == block, () -> {
                invalid = false;
                if (tool == AreaDraft.Tool.OCCUPIED) draft.lining(block);
                else {
                    draft.material(block);
                    tool = AreaDraft.Tool.FILL;
                }
                back();
            });
            g.renderItem(block.asItem().getDefaultInstance(), a + 3, b + 1);
            if (selected == block) g.renderOutline(a - 1, b - 1, 24, 20, 0xffffce82);
            if (ui.mouseX >= a && ui.mouseX < a + 22 && ui.mouseY >= b && ui.mouseY < b + 18)
                label = block.getName().getString();
        }
        g.drawString(ui.font, ui.fit(label, 240), x + 10, y + h - 43, 0xff9fe0ff);
        if (page > 0) ui.button(g, x + 10, y + h - 25, 22, "<", () -> page--);
        if (pages > 1) g.drawCenteredString(ui.font, (page + 1) + "/" + pages, x + 62, y + h - 21, -1);
        if (page + 1 < pages) ui.button(g, x + 92, y + h - 25, 22, ">", () -> page++);
        ui.button(g, x + 176, y + h - 25, 74, tr("cancel"), this::back);
        g.pose().popPose();
    }

    void draw(GuiGraphics g, int width, int height, Runnable close, Runnable apply) {
        right = width - 8;
        bottom = height - 52;
        boolean replace = excavate.getAsBoolean();
        g.fill(0, 0, width, height, 0xff101923);
        int bar = Math.min(480, width - 16), start = (width - bar) / 2, end = start + bar;
        boolean single = draft.single();
        int layer = draft.layer();
        var material = tool == AreaDraft.Tool.OCCUPIED ? draft.lining() : draft.material();
        g.fill(start - 6, 0, end + 6, GRID_TOP - 3, 0xff192c3c);
        g.fill(start - 6, bottom, end + 6, height, 0xff192c3c);
        g.fill(start - 6, GRID_TOP - 3, end + 6, GRID_TOP - 2, 0xff38566d);
        g.fill(start - 6, bottom - 1, end + 6, bottom, 0xff38566d);
        ui.tab(g, start, 5, 44, tr("areaLayer"), null, single, () -> draft.setLayer(layer));
        ui.tab(g, start + 46, 5, 59, tr("areaColumns"), null, !single, draft::columns);
        ui.hint(start, 5, 105, tr("areaLayerHint"));
        int group = Math.min(162, bar - 173);
        ui.button(g, start + 111, 6, 18, "−", () -> draft.setLayer(layer - 1));
        ui.button(g, start + 111 + group - 18, 6, 18, "+", () -> draft.setLayer(layer + 1));
        String heightLabel = single ? UiFrame.layerLabel(layer, grid.height()) : tr("areaMany") + " × " + grid.height();
        ui.hint(start + 130, 6, group - 38, heightLabel);
        if (single && ui.font.width(heightLabel) > group - 40)
            heightLabel = (layer + 1) + "/" + grid.height() + " · Y=" + layer;
        g.drawCenteredString(ui.font, ui.fit(heightLabel, group - 40), start + 111 + group / 2, 10, 0xff9fe0ff);
        int chooser = start + 116 + group;
        ui.button(g, chooser, 6, end - chooser, "", this::openPalette);
        g.renderItem(material.asItem().getDefaultInstance(), chooser + 2, 6);
        String paletteKind = tr(tool == AreaDraft.Tool.OCCUPIED ? "paletteOccupied" : "paletteFill");
        String materialName = material.getName().getString();
        g.drawString(ui.font, ui.fit(end - chooser >= 112 ? paletteKind + " · " + materialName : materialName, end - chooser - 33), chooser + 20, 10, -1);
        g.drawString(ui.font, "▼", end - 11, 10, 0xff9fe0ff);
        ui.hint(chooser, 6, end - chooser, material.getName().getString() + "\n" + tr(tool == AreaDraft.Tool.OCCUPIED ? "occupiedHint" : "fillHint"));
        int x = start;
        for (var option : AreaDraft.Tool.values()) {
            if (option == AreaDraft.Tool.RECTANGLE) continue;
            int w = (bar - 12) / 5;
            String label = tr(option == AreaDraft.Tool.AIR && replace ? "tool.AIR" : option.label);
            if (ui.font.width(label) > w - 5) label = tr("tool." + option.name());
            ui.tab(g, x, 27, w, label, null, tool == option, () -> tool = option);
            ui.hint(x, 27, w, tr(option.label) + "\n" + switch (option) {
                case AIR -> CellLegend.action(PreviewSelection.Cell.AIR, replace);
                case ERASER -> CellLegend.action(PreviewSelection.Cell.SKIP, replace);
                case FILL -> tr("fillHint");
                case OCCUPIED -> tr("occupiedHint");
                case BRUSH -> tr("areaOriginalHint");
                case RECTANGLE -> tr("areaRectangleHint");
            });
            x += w + 3;
        }
        x = start;
        boolean narrow = bar < 433;
        int shapeWidth = narrow ? 32 : 82;
        ui.tab(g, x, 49, shapeWidth, tr(rectangle ? (narrow ? "rectangleTiny" : "rectangle") : "brushMode"),
                null, rectangle, () -> rectangle = !rectangle);
        ui.hint(x, 49, shapeWidth, tr("areaRectangleHint"));
        x += shapeWidth + 6;
        for (int i = 0; i < 3; i++) {
            int sign = i == 2 ? -1 : i;
            String label = i == 0 ? tr(narrow ? "areaAll" : single ? "wholeLayer" : "wholeVolume") : i == 1 ? "↘" : "↗";
            int span = i == 0 ? (narrow ? 32 : 64) : 18;
            ui.tab(g, x, 49, span, label, null, sign == 0 ? draft.allIncluded() : draft.direction() == sign, () -> {
                draft.preset(sign);
                invalid = false;
            });
            ui.hint(x, 49, span, i == 0 ? tr("presetHint") : tr("shapeHint"));
            x += span + 3;
        }
        String spanLabel = tr(narrow ? "widthTiny" : "g.width");
        int labelWidth = ui.font.width(spanLabel) + 5;
        g.drawString(ui.font, spanLabel, x + 2, 54, 0xffaac7dd);
        x += labelWidth;
        ui.button(g, x, 50, 16, "−", () -> draft.resize(-2));
        g.drawCenteredString(ui.font, Integer.toString(draft.span()), x + 29, 54, 0xff9fe0ff);
        ui.button(g, x + 42, 50, 16, "+", () -> draft.resize(2));
        ui.hint(x, 50, 58, tr("shapeHint"));
        int undo = Math.min(108, end - x - 112);
        ui.button(g, end - undo, 50, undo, tr(undo < 78 ? "undoTiny" : "areaUndo") + (undo >= 98 ? " (" + draft.steps() + ")" : ""), this::undo);
        ui.hint(end - undo, 50, undo, tr("areaUndoHint"));
        ui.button(g, end - undo - 49, 50, 46, tr("fitLayer"), () -> { panX = panY = 0; zoom = 1; });
        ui.hint(end - undo - 49, 50, 46, tr("areaPan"));
        int w = grid.width(), d = grid.depth();
        int fit = Math.max(1, Math.min(52, Math.min((right - 12) / w, (bottom - GRID_TOP - 4) / d)));
        size = Math.max(1, (int) Math.round(fit * zoom));
        panX = LayerAxis.clampPan((float) panX, w, size);
        panY = LayerAxis.clampPan((float) panY, d, size);
        left = (8 + right - w * size) / 2 + (int) panX;
        top = (GRID_TOP + bottom - d * size) / 2 + (int) panY;
        int hover = picking ? -1 : cell(ui.mouseX, ui.mouseY);
        g.enableScissor(8, GRID_TOP, right, bottom);
        int gap = size > 4 ? 1 : 0;
        var tiles = new LayerTile.Palette();
        int firstRow = Math.max(0, (GRID_TOP - top) / size), firstColumn = Math.max(0, (8 - left) / size);
        int rows = Math.min(d, Math.ceilDiv(bottom - top, size)), columns = Math.min(w, Math.ceilDiv(right - left, size));
        for (int j = firstRow; j < rows; j++)
            for (int i = firstColumn; i < columns; i++) {
                int id = j * w + i, a = left + i * size, b = top + j * size;
                int index = id + layer * grid.plane();
                var result = selection.result(index, draft);
                int excluded = 0, air = 0;
                if (!single) {
                    result = PreviewSelection.Cell.SKIP;
                    for (int k = id; k < grid.volume(); k += grid.plane()) {
                        var kind = selection.result(k, draft);
                        if (kind == PreviewSelection.Cell.SKIP) excluded++;
                        else if (kind == PreviewSelection.Cell.AIR) air++;
                        else {
                            result = kind;
                            index = k;
                        }
                    }
                    if (air + excluded == grid.height() && air > 0) result = PreviewSelection.Cell.AIR;
                }
                boolean partial = excluded > 0 && excluded < grid.height();
                boolean occupied = result == PreviewSelection.Cell.OCCUPIED;
                boolean placeholder = occupied || result == PreviewSelection.Cell.FILL;
                var state = placeholder ? (occupied ? draft.lining() : draft.material()).defaultBlockState() : blocks[index];
                if (result == PreviewSelection.Cell.BLOCK && state == null) result = PreviewSelection.Cell.AIR;
                boolean solid = result == PreviewSelection.Cell.BLOCK || placeholder;
                if (solid) g.fill(a, b, a + size - gap, b + size - gap, occupied ? 0xff17bac3 : placeholder ? 0xff9865cb : 0xff63c5ab);
                else CellLegend.mark(g, a, b, size - gap, size - gap, result, replace);
                if (single && !solid && size >= 10)
                    CellLegend.reason(g, a, b, size - gap, selection.reason(index, draft));
                visibleTiles[id] = solid ? tiles.get(state, placeholder, occupied) : null;
                partialColumns[id] = partial;
                if (hover == id) {
                    String reason = single ? selection.reason(index, draft) : "";
                    ui.tip = "X " + i + (single ? " Y " + layer : "") + " Z " + j + " · "
                            + tr(single ? "areaOne" : "areaMany") + "\n"
                            + (single ? CellLegend.action(result, replace)
                                    : tr("areaAir") + " " + air + " · " + tr("areaSkip") + " " + excluded
                                    + " · " + tr("areaBlocks") + " " + (grid.height() - air - excluded))
                            + (solid ? "\n" + state.getBlock().getName().getString() : "")
                            + (reason.isEmpty() ? "" : "\n" + tr(reason));
                }
            }
        g.flush();
        var vertices = g.bufferSource().getBuffer(RenderType.text(InventoryMenu.BLOCK_ATLAS));
        var matrix = g.pose().last().pose();
        int inset = Math.min(3, size / 6);
        for (int j = firstRow; j < rows; j++)
            for (int i = firstColumn; i < columns; i++) {
                int id = i + w * j;
                var tile = visibleTiles[id];
                if (tile == null) continue;
                int a = left + i * size, b = top + j * size;
                tile.draw(vertices, matrix, a + inset, b + inset, a + size - gap - inset,
                        b + size - gap - inset, 0xffffffff);
                visibleTiles[id] = null;
            }
        g.flush();
        if (!single && size >= 5) for (int j = firstRow; j < rows; j++)
            for (int i = firstColumn; i < columns; i++)
                if (partialColumns[i + w * j]) g.renderOutline(left + i * size, top + j * size, size - gap, size - gap, 0xffffcc65);
        g.renderOutline(left - 1, top - 1, w * size + 2, d * size + 2, 0xffe6f4ff);
        if (hover >= 0) g.renderOutline(left + hover % w * size, top + hover / w * size, size, size, 0xffffffff);
        g.disableScissor();
        int legend = CellLegend.draw(g, ui, start, bottom + 3, bar, replace);
        String hint = invalid ? tr("emptyFilter") : tr(replace ? "areaReplace" : "areaNoClear") + " · " + tr("areaHint");
        if (invalid) g.fill(start, bottom + 15, end, bottom + 28, 0xff192c3c);
        if (legend == 14 || invalid) g.drawString(ui.font, ui.fit(hint, bar), start, bottom + 17,
                invalid ? 0xffff9877 : 0xffaac7dd);
        String status = net.minecraft.network.chat.Component.translatable("bp.areaCount", draft.included(), grid.volume()).getString();
        int space = bar - 209;
        ui.hint(start, height - 21, space, status + " · " + w + "×" + grid.height() + "×" + d);
        if (ui.font.width(status) > space) status = tr("countShort") + " " + draft.included() + "/" + grid.volume();
        g.drawString(ui.font, ui.fit(status, space), start, height - 17, 0xff8fe4cc);
        ui.button(g, end - 203, height - 21, 129, tr("areaExit"), close);
        ui.button(g, end - 70, height - 21, 70, tr("areaDone"), () -> {
            if (selection.applyArea(draft.area(), draft.plan(), draft.air(), Minecraft.getInstance().player)) apply.run();
            else invalid = true;
        }, true);
        ui.hint(end - 70, height - 21, 70, tr("areaApplyHint"));
        ui.hint(start, bottom + 16, bar, hint + "\n" + tr("areaPan"));
        if (picking) palette(g, width, height);
    }
}
