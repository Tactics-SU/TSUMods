package dk.blueprint;

import static dk.blueprint.UiFrame.tr;

import dk.blueprint.UiFrame.Region;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Смета и переключатели материалов. Фильтр дефицита влияет только на отображение строк. */
final class MaterialPanel {

    private final PreviewSelection selection;
    private final UiFrame ui;
    private final Minecraft minecraft = Minecraft.getInstance();
    private final Font font = minecraft.font;

    MaterialPanel(UiFrame ui, PreviewSelection selection) {
        this.ui = ui;
        this.selection = selection;
    }

    private enum Filter { ALL, MISSING, OMITTED }
    private Filter filter = Filter.ALL;
    private String receipt = "", reason = "";
    boolean autoMe;
    Runnable toggleAutoMe;

    void receipt(net.minecraft.nbt.CompoundTag result) {
        int wanted = result.getInt("meRequested");
        reason = result.getString("meReason");
        receipt = wanted == 0 ? tr(result.getString("notice"))
                : tr("got") + " " + result.getInt("meDelivered") + "/" + wanted;
    }
    private java.util.function.Consumer<String> request;
    private final java.util.List<Region> requests = new java.util.ArrayList<>();

    void requester(java.util.function.Consumer<String> action) {
        request = action;
        receipt = reason = "";
        requests.clear();
    }

    boolean middle(double x, double y) {
        for (var region : requests) if (region.hit(x, y)) {
            region.click().run();
            return true;
        }
        return false;
    }
    private int stockScroll, maxStockScroll;

    void resetScroll() {
        filter = Filter.ALL;
        stockScroll = 0;
    }

    void scroll(double dy) {
        stockScroll = Math.clamp(stockScroll - (int) dy, 0, maxStockScroll);
    }

    void draw(
            GuiGraphics g,
            int previewRight,
            int panelRight,
            int panelTop,
            int panelBottom,
            boolean editable,
            Runnable work) {
        requests.clear();
        int x = previewRight + 3, width = panelRight - x - 3;
        g.fill(previewRight, panelTop, panelRight, panelTop + 26, 0xff1f3547);
        g.fill(previewRight, panelTop + 25, panelRight, panelTop + 26, 0xff38566d);
        int missing = 0;
        for (var item : selection.materials()) if (selection.deficit(item) > 0) missing++;
        if (filter == Filter.OMITTED && !selection.filtered()) filter = Filter.ALL;
        boolean unchecked = selection.materials().stream().anyMatch(m -> m.stack().isEmpty() && !selection.disabled(m));
        String badge = missing > 0 ? tr("missingShort") + " " + missing : unchecked ? tr("unverified") : "✓";
        if (font.width(badge) + font.width(tr("materials")) + 6 > width && missing > 0)
            badge = tr("missingTiny") + " " + missing;
        int room = width - font.width(badge) - 5;
        g.drawString(font, ui.fit(tr("materials"), room), x, panelTop + 9, 0xfff0f7ff);
        if (!selection.materials().isEmpty()) g.drawString(font, badge, x + width - font.width(badge),
                panelTop + 9, missing > 0 ? 0xffffd074 : 0xff79e2b0);
        ui.hint(x, panelTop + 2, width, (missing > 0 ? tr("missingShort") + " " + missing + "\n" : "") + tr("stockHelp"));
        if (!selection.loaded()) return;
        if (toggleAutoMe != null) {
            panelBottom -= 19;
            String label = tr("autoMe");
            if (font.width(label) + 18 > width) label = tr("autoMeShort");
            ui.tab(g, x, panelBottom - 1, width, (autoMe ? "✓ " : "– ") + label, null, autoMe, toggleAutoMe);
            ui.hint(x, panelBottom, width, tr("autoMe") + "\n" + tr("autoMeHint"));
        }
        drawTabs(g, x, panelTop + 29, width);

        int start = panelTop + 51;
        int bottom = panelBottom - 5;
        if (request != null) {
            bottom -= 19;
            if (missing > 0) {
                var action = request;
                String label = tr("meAll") + " (" + missing + ")";
                ui.tab(g, x, bottom, width, font.width(label) <= width - 20 ? label : tr("meAllShort"),
                        PanelIcon.TERMINAL, true, () -> action.accept(MeSupply.ALL_MISSING));
                ui.hint(x, bottom, width, tr("meAllHint"));
            } else if (selection.loaded()) {
                g.drawCenteredString(font, ui.fit(tr(unchecked ? "itemsReady" : "supplied"), width), x + width / 2, bottom + 4, 0xff79e2b0);
            }
            if (!receipt.isEmpty()) {
                bottom -= 14;
                String status = reason.isEmpty() ? receipt : receipt + " · " + tr(reason);
                g.drawCenteredString(font, ui.fit(status, width), x + width / 2, bottom + 2,
                        reason.isEmpty() ? 0xff79e2b0 : 0xffffd074);
                ui.hint(x, bottom, width, status);
            }
        }
        if (editable && selection.filtered()) {
            bottom -= 19;
            var rule = selection.rule;
            var rules = MaterialFilter.Removal.values();
            for (int i = 0; i < rules.length; i++) {
                var choice = rules[i];
                int a = x + width * i / rules.length, slot = width * (i + 1) / rules.length - (a - x) - 1;
                String label = tr("short." + choice.name());
                if (font.width(label) > slot - 4) label = tr("tiny." + choice.name());
                ui.tab(g, a, bottom, slot, label, null, choice == rule, () -> selection.changeRule(choice));
                ui.hint(a, bottom, slot, tr("removal." + choice.name()) + "\n" + tr("removalHelp"));
            }
            bottom -= 19;
            String restore = tr("restore") + " (" + selection.filterCount() + ")";
            ui.button(g, x, bottom, width, font.width(restore) <= width - 4 ? restore : tr("restore"), () -> {
                selection.restoreAll();
                filter = Filter.ALL;
            });
            ui.hint(x, bottom, width, tr("restoreHelp"));
        }
        boolean twoLines = bottom - start >= 72 && selection.materials().stream()
                .anyMatch(m -> font.width(m.label()) > width - 35 - (request == null ? 0 : 20));
        int step = twoLines ? 36 : 27;
        int visible = Math.max(1, (bottom - start) / step);
        int total = 0;
        for (var item : selection.materials()) if (show(item)) total++;
        maxStockScroll = Math.max(0, total - visible);
        stockScroll = Math.clamp(stockScroll, 0, maxStockScroll);
        if (total == 0 && selection.loaded())
            g.drawCenteredString(font, ui.fit(tr("emptyList"), width), x + width / 2, start + 5, 0xffb2c9dc);
        UiFrame.scrollbar(g, panelRight - 3, start, bottom, stockScroll, maxStockScroll, visible);
        int n = 0, rowY = start;
        for (var item : selection.materials()) {
            if (!show(item)) continue;
            if (n++ < stockScroll) continue;
            if (rowY + step > bottom) break;
            drawRow(g, item, previewRight, maxStockScroll > 0 ? panelRight - 3 : panelRight, rowY, step - 1,
                    editable && selection.editable(item), work);
            rowY += step;
        }
    }

    private void drawTabs(GuiGraphics g, int x, int y, int width) {
        int count = selection.filtered() ? 3 : 2;
        int all = count == 2 ? width / 2 : Math.min(width / count, font.width(tr("allTypes")) + 10);
        int other = (width - all) / (count - 1);
        for (int i = 0; i < count; i++) {
            var target = Filter.values()[i];
            String name = tr(switch (target) {
                case ALL -> "allTypes";
                case MISSING -> "missingFilter";
                case OMITTED -> "omitted";
            });
            int w = (i == 0 ? all : other) - 1;
            String label = font.width(name) <= w - 3 ? name : i == 1 ? "−" : "×";
            ui.tab(g, x, y, w - 1, label, null, filter == target, () -> {
                filter = target;
                stockScroll = 0;
            });
            ui.hint(x, y, w, name);
            x += w + 1;
        }
    }

    private void drawRow(
            GuiGraphics g,
            PreviewSelection.Material item,
            int previewRight,
            int panelRight,
            int rowY,
            int height,
            boolean editable,
            Runnable work) {
        boolean low = item.have() < selection.need(item), off = selection.disabled(item);
        boolean canRequest = request != null && selection.deficit(item) > 0;
        int right = canRequest ? panelRight - 20 : panelRight;
        if (canRequest) {
            var action = request;
            Runnable pull = () -> action.accept(item.id());
            requests.add(new Region(previewRight + 2, rowY, panelRight - previewRight - 4,
                    height, pull, () -> {}));
            int buttonY = rowY + (height - 16) / 2;
            ui.button(g, right, buttonY, 18, tr("me"), pull);
            if (ui.mouseX >= right && ui.mouseX < right + 18 && ui.mouseY >= buttonY && ui.mouseY < buttonY + 16)
                ui.tip = item.label() + "\n" + tr("meHint") + " " + (selection.need(item) - item.have());
        }
        var region =
                new Region(
                        previewRight + 2,
                        rowY,
                        right - previewRight - 4,
                        height,
                        () -> selection.toggle(item),
                        () -> {
                            if (LootFrames.isFrame(item.id())) return;
                            work.run();
                            if (selection.focus().equals(item.id()))
                                selection.focusMaterial("", false);
                            else selection.focusMaterial(item.id(), off);
                        });
        if (editable) ui.control(region);
        boolean hover = region.hit(ui.mouseX, ui.mouseY);
        if (selection.focus().equals(item.id()))
            g.fill(previewRight + 2, rowY, right - 2, rowY + height, 0xff235c68);
        else if (hover || off)
            g.fill(
                    previewRight + 2,
                    rowY,
                    right - 2,
                    rowY + height,
                    hover ? 0xff365069 : 0xff362e39);
        g.fill(previewRight + 2, rowY + height, panelRight - 2, rowY + height + 1, 0xff294055);
        int top = rowY + (height - 16) / 2;
        int left = previewRight + 4;
        if (editable) {
            int color = off ? 0xffb2c9dc : 0xff79e2b0;
            g.renderOutline(left, top + 2, 11, 11, color);
            if (!off) UiFrame.tick(g, left + 2, top + 4, color);
        }
        left += 13;
        if (!item.stack().isEmpty()) g.renderItem(item.stack(), left, top);
        else if (item.id().equals("block/minecraft:water"))
            g.renderItem(net.minecraft.world.item.Items.WATER_BUCKET.getDefaultInstance(), left, top);
        else g.drawString(font, "?", left + 4, top + 4, 0xffa4c6de);
        int required = selection.need(item);
        int omitted = item.need() - required;
        int x = left + 18, width = right - x - 3;
        String count = off ? tr("omitted") : item.have() + "/" + required;
        String extra = off ? "" : low ? "  −" + (required - item.have()) : " ✓";
        String spaced = item.have() + " / " + required;
        if (!off && font.width(spaced + extra) <= width) count = spaced;
        if (font.width(count + extra) <= width) count += extra;
        boolean water = item.id().equals("block/minecraft:water");
        if (!off && item.stack().isEmpty()) count = water ? selection.waterMb() + " mB · ?" : required + " · ?";
        var lines = ui.wrap(item.label(), width, height > 30 ? 2 : 1);
        int textY = rowY + (height - lines.size() * 10 - 9) / 2;
        for (var line : lines) {
            g.drawString(font, line, x, textY, off ? 0xffb2c9dc : 0xffeef6fa);
            if (off) g.fill(x, textY + 4, x + font.width(line), textY + 5, 0xffb2c9dc);
            textY += 10;
        }
        g.drawString(font, ui.fit(count, width), x, textY + 1, off || item.stack().isEmpty() ? 0xffb2c9dc : low ? 0xffffd074 : 0xff79e2b0);
        if (hover) {
            ui.tip =
                    item.label()
                            + "\n"
                            + tr("available")
                            + " "
                            + item.have()
                            + " · "
                            + tr("required")
                            + " "
                            + required;
            if (item.stack().isEmpty())
                ui.tip = item.label() + "\n" + (water ? selection.waterMb() + " mB · " : "") + tr("noStockCheck");
            if (omitted > 0)
                ui.tip +=
                        "\n"
                                + tr("originalCount")
                                + " "
                                + item.need()
                                + " · "
                                + tr("omitted")
                                + " "
                                + omitted;
            if (canRequest) ui.tip += "\n" + tr("meHint") + " " + (required - item.have());
            if (editable) {
                String hint = LootFrames.isFrame(item.id()) ? "frameToggle" : off ? "includeHint" : "isolate";
                ui.tip += "\n" + tr(hint);
            }
        }
    }

    private boolean show(PreviewSelection.Material item) {
        return switch (filter) {
            case ALL -> true;
            case MISSING -> selection.deficit(item) > 0;
            case OMITTED -> selection.disabled(item) || selection.need(item) < item.need();
        };
    }
}
