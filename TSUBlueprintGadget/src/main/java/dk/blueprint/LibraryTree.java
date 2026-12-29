package dk.blueprint;

import static dk.blueprint.UiFrame.tr;

import dk.blueprint.UiFrame.Region;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Левая панель каталога. Сохраняет положение раскрытой папки при смене страницы. */
final class LibraryTree {
    static final class View {
        String parent = "", id = "";
        int page, scroll;
        double left, right;
        boolean collapsed;
    }

    private static final Map<UUID, View> views = new HashMap<>();

    interface Events {
        void navigate(String parent, int filter, int page);

        void choose(CompoundTag row, boolean context, int offset);

        void newFolder();

        void manage();

        void work();
    }

    private final Events events;
    private final UiFrame ui;
    private final Font font;
    final View view;
    private final String active;
    private int maxScroll, filter;
    private String anchor = "", reveal = "";
    private int anchorY;
    private CompoundTag page = new CompoundTag();

    LibraryTree(UiFrame ui, UUID library, String active, Events events) {
        this.ui = ui;
        this.font = ui.font;
        this.events = events;
        this.active = active;
        view = views.computeIfAbsent(library, k -> new View());
    }

    void scroll(double delta) {
        view.scroll = Math.clamp(view.scroll - (int) (delta * 22), 0, maxScroll);
    }

    void anchor(String id, int panelTop) {
        anchor = id;
        anchorY = panelTop;
    }

    void filter(int filter) {
        this.filter = filter;
    }

    String folderTitle() {
        return view.parent.isEmpty() ? tr("rootFolder") : page.getString("title");
    }

    void writePage(CompoundTag req) {
        req.putInt("filter", filter);
        req.putInt("page", view.page);
        if (!anchor.isEmpty()) {
            req.putString("anchor", anchor);
            anchor = "";
        }
    }

    void receive(CompoundTag data) {
        page = data;
        view.parent = data.getString("parent");
        view.page = data.getInt("page");
        reveal = data.getString("anchor");
    }

    CompoundTag current() {
        for (Tag tag : page.getList("rows", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) tag;
            if (row.getString("id").equals(view.id)) return row;
        }
        return new CompoundTag();
    }

    void draw(
            GuiGraphics g,
            float delta,
            EditBox search,
            int panelLeft,
            int panelTop,
            int previewLeft,
            int panelBottom,
            boolean manage, boolean work) {
        int cursorX = ui.mouseX, cursorY = ui.mouseY;
        int width = previewLeft - panelLeft;
        g.fill(panelLeft, panelTop, previewLeft, panelTop + 26, 0xff1f3547);
        g.fill(panelLeft, panelTop + 25, previewLeft, panelTop + 26, 0xff38566d);
        String heading = tr("library");
        int titleX = panelLeft + 17;
        int room = previewLeft - 4 - titleX;
        if (work) {
            // На узкой панели сначала убираем стрелку, затем оставляем кнопку со всплывающей подписью.
            String action = tr("work") + " ›";
            int budget = room - font.width(heading) - 2;
            if (font.width(action) + 6 > budget) action = tr("work");
            if (font.width(action) + 6 > budget) action = "›";
            int w = Math.max(19, font.width(action) + 6);
            ui.tab(g, previewLeft - w - 4, panelTop + 4, w, action, null, false, events::work);
            ui.hint(previewLeft - w - 4, panelTop + 4, w, tr("work"));
            room -= w + 2;
        }
        PanelIcon.FOLDER.draw(g, panelLeft + 4, panelTop + 7, 0xffffce7e);
        g.drawString(font, ui.fit(heading, room), titleX, panelTop + 9, 0xffeef6fa);
        g.fill(panelLeft + 4, panelTop + 29, previewLeft - 4, panelTop + 47, 0xff0f1d29);
        g.renderOutline(panelLeft + 4, panelTop + 29, width - 8, 18,
                search.isFocused() ? 0xff75d6ff : 0xff496278);
        search.setWidth(width - 16);
        search.render(g, cursorX, cursorY, delta);
        int step = (width - 8) / 5;
        int x = panelLeft + (width - 5 * step) / 2, y = panelTop + 49;
        PanelIcon.UP.button(ui, g, x, y, step - 1, () -> {
            anchor(view.parent, 0);
            events.navigate(page.getString("up"), 0, 0);
        });
        PanelIcon.HOME.button(ui, g, x + step, y, step - 1, () -> events.navigate("", 0, 0));
        PanelIcon.CREATE.button(ui, g, x + 2 * step, y, step - 1, events::newFolder);
        PanelIcon.STAR.button(ui, g, x + 3 * step, y, step - 1, () -> events.navigate("", 1, 0));
        PanelIcon.CLOCK.button(ui, g, x + 4 * step, y, step - 1, () -> events.navigate("", 2, 0));
        if (filter != 0) {
            int mark = x + (filter == 1 ? 3 : 4) * step;
            g.fill(mark, y + 15, mark + step - 1, y + 16, 0xff75d6ff);
        }
        int start = y + 19;
        if (filter != 0 || !view.parent.isEmpty()) {
            String title = filter == 0 ? "‹ " + folderTitle() : tr(filter == 1 ? "favorites" : "recent");
            g.drawString(font, ui.fit(title, width - 10), panelLeft + 5, start + 2, 0xff83dbff);
            ui.hint(panelLeft + 2, start, width - 4, title);
            if (filter == 0) ui.regions.add(new Region(panelLeft + 2, start, width - 4, 14, () -> {
                anchor(view.parent, 0);
                events.navigate(page.getString("up"), 0, 0);
            }, () -> {}));
            start += 14;
        }
        int pages = Math.max(1, (page.getInt("total") + Catalog.PAGE - 1) / Catalog.PAGE);
        drawRows(g, panelLeft, start, previewLeft, pages > 1 ? panelBottom - 19 : panelBottom, manage);
        if (pages <= 1) return;
        if (view.page > 0) ui.button(
                g,
                panelLeft + 2,
                panelBottom - 19,
                19,
                "<",
                () -> events.navigate(view.parent, filter, Math.max(0, view.page - 1)));
        g.drawCenteredString(
                font,
                (view.page + 1) + "/" + pages,
                (panelLeft + previewLeft) / 2,
                panelBottom - 15,
                0xffb5c8db);
        if (view.page + 1 < pages) ui.button(
                g,
                previewLeft - 21,
                panelBottom - 19,
                19,
                ">",
                () -> events.navigate(view.parent, filter, Math.min(pages - 1, view.page + 1)));
    }

    private void drawRows(
            GuiGraphics g,
            int panelLeft,
            int panelTop,
            int previewLeft,
            int panelBottom,
            boolean manage) {
        if (manage)
            ui.button(
                    g,
                    panelLeft + 3,
                    panelBottom - 19,
                    previewLeft - panelLeft - 6,
                    tr("manage"),
                    events::manage);
        int start = panelTop, end = panelBottom - 22;
        if (!manage) g.drawCenteredString(font, ui.fit(tr("browseHint"), previewLeft - panelLeft - 6),
                (panelLeft + previewLeft) / 2, panelBottom - 15, 0xffa4c6de);
        record Line(CompoundTag row, int offset, int indent, List<String> lines, int height) {}
        var layout = new ArrayList<Line>();
        int total = 0;
        for (Tag tag : page.getList("rows", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) tag;
            String id = row.getString("id");
            int indent = Math.min(row.getInt("depth") * 10, (previewLeft - panelLeft) / 3);
            int marker = row.getBoolean("folder") ? 10 : 0;
            String prefix = row.getBoolean("star") ? "★ " : "";
            var lines =
                    ui.wrap(
                            prefix + row.getString("name"),
                            previewLeft - panelLeft - indent - marker - (active.equals(id) ? 38 : 25),
                            2);
            int h = 11 + lines.size() * 10;
            if (id.equals(reveal))
                view.scroll = total - Math.clamp(anchorY, 0, Math.max(0, end - start - h - 16));
            layout.add(new Line(row, total, indent, lines, h));
            total += h;
        }
        reveal = "";
        maxScroll = Math.max(0, total - (end - start));
        view.scroll = Math.clamp(view.scroll, 0, maxScroll);
        if (layout.isEmpty()) g.drawCenteredString(font, ui.fit(tr("emptyTree"), previewLeft - panelLeft - 8),
                (panelLeft + previewLeft) / 2, start + 5, 0xffa4c6de);
        g.enableScissor(panelLeft, start, previewLeft, end);
        for (var line : layout) {
            var row = line.row();
            String id = row.getString("id");
            int cy = start + line.offset() - view.scroll, h = line.height();
            if (cy + h <= start || cy >= end) continue;
            var region =
                    new Region(
                            panelLeft + 2,
                            Math.max(cy, start),
                            previewLeft - panelLeft - 4,
                            Math.min(end, cy + h) - Math.max(cy, start),
                            () -> events.choose(row, false, cy - start),
                            () -> events.choose(row, true, cy - start));
            ui.control(region);
            boolean hover = region.hit(ui.mouseX, ui.mouseY);
            if (hover) ui.tip = row.getString("name") + (active.equals(id) ? "\n" + tr("activeTool") : "");
            if (hover || view.id.equals(id) || view.parent.equals(id))
                g.fill(
                        panelLeft + 2,
                        cy,
                        previewLeft - 2,
                        cy + h - 1,
                        hover ? 0xff365069 : 0xff1d5876);
            if (view.id.equals(id)) g.fill(panelLeft + 2, cy, panelLeft + 4, cy + h - 1, 0xff75d6ff);
            if (active.equals(id)) UiFrame.tick(g, previewLeft - 14, cy + 6, 0xff79e2b0);
            int left = panelLeft + 6 + line.indent();
            if (line.indent() > 0) g.fill(left - 6, cy, left - 5, cy + h, 0xff496278);
            if (row.getBoolean("folder")) {
                boolean open = row.getBoolean("open");
                for (int i = 0; i < 4; i++) {
                    if (open) g.fill(left + i, cy + 8 + i, left + 7 - i, cy + 9 + i, 0xffffce7e);
                    else g.fill(left + 1 + i, cy + 6 + i, left + 2 + i, cy + 13 - i, 0xffffce7e);
                }
                left += 10;
                (open ? PanelIcon.OPEN_FOLDER : PanelIcon.FOLDER).draw(g, left, cy + 5, 0xffffce7e);
            } else PanelIcon.DOCUMENT.draw(g, left, cy + 5, 0xff9ed6fa);
            left += 14;
            for (int i = 0; i < line.lines().size(); i++)
                g.drawString(
                        font,
                        line.lines().get(i),
                        left,
                        cy + 6 + 10 * i,
                        row.getBoolean("folder") ? 0xffffce7e : 0xffdcecf6);
        }
        g.disableScissor();
        UiFrame.scrollbar(g, previewLeft - 3, start, end, view.scroll, maxScroll, end - start);
    }
}
