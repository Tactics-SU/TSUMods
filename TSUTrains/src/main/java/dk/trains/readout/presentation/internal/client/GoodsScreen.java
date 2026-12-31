package dk.trains.readout.presentation.internal.client;

import dk.trains.readout.presentation.internal.GoodsView;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

import java.util.Locale;

public final class GoodsScreen<M extends AbstractContainerMenu & GoodsView>
        extends AbstractContainerScreen<M> {
    public enum Size {
        S(12, 5),
        M(18, 7),
        L(24, 9);
        final int columns, rows, width, height;

        Size(int columns, int rows) {
            this.columns = columns;
            this.rows = rows;
            width = columns * 18 + 30;
            height = rows * 18 + 142;
        }

        boolean fits(int w, int h) {
            return width + 4 <= w && height + 4 <= h;
        }
    }

    private static final int GRID = 46,
            INK = CargoUi.INK,
            TEAL = CargoUi.TEAL,
            GOLD = CargoUi.GOLD,
            TEXT = 0xffedf2f2,
            MUTED = 0xffaac2c6,
            BUTTON = 0xff3b5059;
    private Size size;
    private int choices;

    private int switchX() {
        return imageWidth - 6 - 21 * choices;
    }

    private boolean overSwitch(int x, int y) {
        return choices > 1 && x >= switchX() && x < imageWidth - 6 && y >= 2 && y < 18;
    }

    private EditBox search;
    private final int[] filtered;
    private final int[] matches = new int[4];
    private final int[] occupied = new int[4];
    private int count, section = -1, revision = -1;
    private int row;
    private int grab = -1;
    private boolean pressedControl;
    private String query = "";

    public GoodsScreen(M menu, Inventory inv, Component title) {
        super(menu, inv, title);
        filtered = new int[menu.sectionSize()];
    }

    @Override
    protected void init() {
        int anchor = size == null ? 0 : row * size.columns;
        choices = 0;
        for (var choice : Size.values()) {
            if (choice.fits(width, height)) {
                choices++;
            }
        }
        size =
                Size.values()[
                        Math.clamp(
                                ClientConfig.goodsSize().ordinal(), 0, Math.max(0, choices - 1))];
        imageWidth = size.width;
        imageHeight = size.height;
        super.init();
        grab = -1;
        hoveredSlot = null;
        String old = search == null ? "" : search.getValue();
        int left = 8 + menu.sectionCount() * 24;
        search =
                addRenderableWidget(
                        new EditBox(
                                font,
                                leftPos + left + 2,
                                topPos + 24,
                                imageWidth - left - 66,
                                15,
                                Component.translatable("tsutrains.goods.search")));
        search.setHint(Component.translatable("tsutrains.goods.search"));
        search.setValue(old);
        search.setResponder(
                value -> {
                    query = value.strip().toLowerCase(Locale.ROOT);
                    row = 0;
                    refresh();
                    if (!query.isEmpty() && count == 0) {
                        nextMatch();
                    }
                });
        int x = imageWidth / 2 - 80;
        for (int i = 0; i < 36; i++) {
            menu.position(
                    menu.totalSlots() + i,
                    x + i % 9 * 18,
                    imageHeight - 84 + i / 9 * 18 + (i >= 27 ? 4 : 0));
        }
        row = anchor / size.columns;
        refresh();
    }

    private void refresh() {
        if (section != menu.section()) {
            section = menu.section();
            row = 0;
        }
        revision = menu.revision();
        count = 0;
        for (int s = 0; s < menu.sectionCount(); s++) {
            occupied[s] = matches[s] = 0;
            for (int j = 0; j < menu.sectionSize(); j++) {
                if (menu.isPadding(s, j)) {
                    continue;
                }
                int id = s * menu.sectionSize() + j;
                var stack = menu.getSlot(id).getItem();
                if (!stack.isEmpty()) {
                    occupied[s]++;
                }
                if (!query.isEmpty()
                        && (stack.isEmpty()
                                || !stack.getHoverName()
                                        .getString()
                                        .toLowerCase(Locale.ROOT)
                                        .contains(query))) {
                    continue;
                }
                matches[s]++;
                if (s == section) {
                    filtered[count++] = id;
                }
            }
        }
        positionSlots();
    }

    int maxRow() {
        return Math.max(0, Math.ceilDiv(count, size.columns) - size.rows);
    }

    private void positionSlots() {
        hoveredSlot = null;
        row = Math.clamp(row, 0, maxRow());
        for (int i = 0; i < menu.totalSlots(); i++) {
            menu.hideCargoSlot(i);
        }
        int offset = row * size.columns;
        for (int i = 0; i < size.columns * size.rows && offset + i < count; i++) {
            menu.position(
                    filtered[offset + i],
                    9 + i % size.columns * 18,
                    GRID + 1 + i / size.columns * 18);
        }
    }

    private void nextMatch() {
        for (int step = 1; step < menu.sectionCount(); step++) {
            int next = (section + step) % menu.sectionCount();
            if (matches[next] > 0) {
                send(next);
                return;
            }
        }
    }

    private void send(int id) {
        if (!menu.clickMenuButton(minecraft.player, id)) {
            return;
        }
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        row = 0;
        refresh();
    }

    private int track() {
        return size.rows * 18;
    }

    private int thumb() {
        return Math.max(14, track() * size.rows / (size.rows + maxRow()));
    }

    private int top() {
        return maxRow() == 0 ? 0 : Math.round((track() - thumb()) * (float) row / maxRow());
    }

    private void drag(double y) {
        int travel = track() - thumb();
        if (travel > 0) {
            scroll(Math.round((float) (y - topPos - GRID - grab) * maxRow() / travel));
        }
    }

    private void scroll(int target) {
        if (isQuickCrafting) {
            return;
        }
        int next = Math.clamp(target, 0, maxRow());
        if (next != row) {
            row = next;
            positionSlots();
        }
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (search.isFocused()) {
            if (key == 257 || key == 335) {
                nextMatch();
                return true;
            }
            if (key != 256) {
                search.keyPressed(key, scan, mods);
                return true;
            }
        }
        if (key == 268 || key == 269) {
            scroll(key == 268 ? 0 : maxRow());
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy == 0) {
            return false;
        }
        scroll(row + (dy < 0 ? 1 : -1) * Math.max(1, (int) Math.abs(dy)));
        return true;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        int a = (int) x - leftPos, b = (int) y - topPos;
        if (!search.isMouseOver(x, y)) {
            search.setFocused(false);
        }
        if (button == 0 && !isQuickCrafting) {
            if (a >= imageWidth - 19 && a < imageWidth - 6 && b >= GRID && b < GRID + track()) {
                grab = b - GRID - top();
                if (grab < 0 || grab >= thumb()) {
                    grab = thumb() / 2;
                    drag(y);
                }
                return true;
            }
            if (overSwitch(a, b)) {
                var choice = Size.values()[(a - switchX()) / 21];
                ClientConfig.selectGoodsSize(choice);
                if (size != choice) {
                    rebuildWidgets();
                }
                pressedControl = true;
                return true;
            }
            if (b >= 22 && b < 41) {
                if (a >= 7 && a < 7 + menu.sectionCount() * 24) {
                    send((a - 7) / 24);
                    pressedControl = true;
                    return true;
                }
                if (a >= imageWidth - 57 && a < imageWidth - 7) {
                    send(GoodsView.SORT);
                    pressedControl = true;
                    return true;
                }
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button == 0 && grab >= 0) {
            drag(y);
            return true;
        }
        if (button == 0 && pressedControl) {
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (button == 0 && (grab >= 0 || pressedControl)) {
            grab = -1;
            pressedControl = false;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float partial) {
        if (!isQuickCrafting && (section != menu.section() || revision != menu.revision())) {
            refresh();
        }
        super.render(g, x, y, partial);
        renderTooltip(g, x, y);
        int a = x - leftPos, b = y - topPos;
        if (overSwitch(a, b)) {
            var choice = Size.values()[(a - switchX()) / 21];
            String dimensions = choice.columns + " × " + choice.rows;
            g.renderTooltip(font, Component.literal(dimensions), x, y);
        } else if (a >= 7 && a < 7 + menu.sectionCount() * 24 && b >= 22 && b < 41) {
            int s = (a - 7) / 24;
            g.renderTooltip(
                    font,
                    Component.translatable("tsutrains.goods.section")
                            .append(" " + (s + 1) + " · ")
                            .append(CargoUi.amount(occupied[s], menu.limit(s))),
                    x,
                    y);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font, title, 8, 6, TEXT, false);
        String stats =
                query.isEmpty()
                        ? occupied[section] + " / " + menu.limit(section)
                        : matches[section] + " / " + occupied[section];
        g.drawString(
                font,
                stats,
                (choices > 1 ? switchX() - 8 : imageWidth - 8) - font.width(stats),
                6,
                occupied[section] > menu.limit(section) ? CargoUi.OVER : TEXT,
                false);
        for (int i = 0; choices > 1 && i < choices; i++) {
            var choice = Size.values()[i];
            int x = switchX() + i * 21;
            boolean active = choice == size;
            g.fill(x, 3, x + 19, 17, active ? GOLD : 0xff20454c);
            g.drawCenteredString(font, choice.name(), x + 10, 6, active ? INK : TEXT);
        }
        for (int i = 0; i < menu.sectionCount(); i++) {
            int x = 7 + i * 24;
            g.fill(x, 22, x + 22, 41, i == section ? TEAL : BUTTON);
            g.drawCenteredString(
                    font,
                    menu.label(i),
                    x + 11,
                    27,
                    query.isEmpty() || matches[i] > 0 ? TEXT : MUTED);
            g.fill(x, 39, x + 22, 41, INK);
            g.fill(x, 39, x + 22 * menu.groups(i) / menu.maxGroups(i), 41, GOLD);
        }
        g.fill(imageWidth - 57, 22, imageWidth - 7, 41, BUTTON);
        g.drawCenteredString(
                font, Component.translatable("tsutrains.goods.sort"), imageWidth - 32, 27, TEXT);
        if (count == 0) {
            g.drawCenteredString(
                    font,
                    Component.translatable("tsutrains.goods.empty"),
                    imageWidth / 2,
                    GRID + track() / 2 - 4,
                    MUTED);
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        int x = leftPos, y = topPos;
        g.fill(x - 2, y - 2, x + imageWidth + 2, y + imageHeight + 2, INK);
        g.fill(x, y, x + imageWidth, y + imageHeight, 0xff25333a);
        g.fill(x, y, x + imageWidth, y + 19, TEAL);
        g.fill(x + 8, y + GRID, x + 8 + 18 * size.columns, y + GRID + track(), INK);
        int bar = x + imageWidth - 18, t = y + GRID + top();
        g.fill(bar, y + GRID, bar + 11, y + GRID + track(), INK);
        g.fill(
                bar + 1,
                t + 1,
                bar + 10,
                t + thumb() - 1,
                maxRow() == 0 ? BUTTON : grab >= 0 ? GOLD : 0xff65b8b8);
        if (maxRow() > 0) {
            for (int dy = -2; dy <= 2; dy += 2) {
                g.fill(bar + 3, t + thumb() / 2 + dy, bar + 8, t + thumb() / 2 + dy + 1, TEAL);
            }
        }
        for (var slot : menu.slots) {
            if (slot.isActive()) {
                int sx = x + slot.x, sy = y + slot.y;
                g.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0xff61747c);
                g.fill(sx, sy, sx + 16, sy + 16, INK);
            }
        }
    }

    Size gridSize() {
        return size;
    }

    int gridChoices() {
        return choices;
    }

    int firstRow() {
        return row;
    }

    void setSearch(String value) {
        search.setValue(value);
    }
}
