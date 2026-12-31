package dk.trains.readout.presentation.internal.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;

import dk.trains.readout.presentation.internal.WorkbenchView;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.DyeColor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class WorksScreen<M extends AbstractContainerMenu & WorkbenchView>
        extends AbstractContainerScreen<M> {
    static final int GOLD = CargoUi.GOLD, INK = CargoUi.INK, GRAY = 0xff32424b, TEXT = CargoUi.TEXT;
    private final List<RunnableHit> hits = new ArrayList<>();

    record RunnableHit(int x, int y, int w, int h, Runnable run) {
        boolean has(double a, double b) {
            return a >= x && a < x + w && b >= y && b < y + h;
        }
    }

    private int zone;
    private boolean inside;

    private Component hint;

    public WorksScreen(M menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 316;
        imageHeight = 232;
    }

    private Component t(String key) {
        return Component.translatable("tsutrains." + key);
    }

    private void send(int id) {
        if (id != WorkbenchView.ME
                && id != WorkbenchView.BUILD
                && !menu.clickMenuButton(minecraft.player, id)) {
            return;
        }
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    private void pick(int x, int y) {
        String path =
                "textures/gui/workbench/"
                        + menu.selected().id()
                        + (menu.straight() ? "_straight" : "")
                        + (inside ? "_inside" : "");
        for (int i = 0; i < menu.selected().channels(); i++) {
            var resource = ResourceLocation.fromNamespaceAndPath("tsutrains", path + i + ".png");
            try (var stream = minecraft.getResourceManager().open(resource);
                    var image = NativeImage.read(stream)) {
                int px = (2 * x + 1) * image.getWidth() / 328,
                        py = (2 * y + 1) * image.getHeight() / 110;
                if ((image.getPixelRGBA(px, py) >>> 24) > 0) {
                    zone = i;
                    return;
                }
            } catch (IOException missing) {
                return;
            }
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (menu.layout() == null
                && button == 0
                && x >= leftPos + 7
                && x < leftPos + 171
                && y >= topPos + 42
                && y < topPos + 97) {
            pick((int) x - leftPos - 7, (int) y - topPos - 42);
            return true;
        }
        if (button == 0) {
            for (var hit : hits) {
                if (hit.has(x - leftPos, y - topPos)) {
                    hit.run.run();
                    return true;
                }
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        hint = null;
        super.render(g, mx, my, partial);
        if (hint != null) {
            g.renderTooltip(font, hint, mx, my);
        } else {
            renderTooltip(g, mx, my);
        }
    }

    private void button(
            GuiGraphics g,
            int x,
            int y,
            int w,
            int h,
            Component label,
            boolean on,
            boolean enabled,
            Runnable run) {
        g.fill(x, y, x + w, y + h, on ? GOLD : enabled ? GRAY : INK);
        g.drawString(
                font,
                font.plainSubstrByWidth(label.getString(), w - 4),
                x + 4,
                y + (h - 8) / 2,
                on ? INK : enabled ? TEXT : 0xff819098,
                false);
        if (enabled) {
            hits.add(new RunnableHit(x, y, w, h, run));
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        g.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xff212d34);
        g.fill(leftPos, topPos, leftPos + imageWidth, topPos + 16, INK);
        g.fill(leftPos + 7, topPos + 42, leftPos + 171, topPos + 97, 0xffb7c8ce);
        for (var slot : menu.slots) {
            int x = leftPos + slot.x, y = topPos + slot.y;
            g.fill(x - 1, y - 1, x + 17, y + 17, slot.index == 0 ? GOLD : GRAY);
            g.fill(x, y, x + 16, y + 16, INK);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        hits.clear();
        int a = mx - leftPos, b = my - topPos;
        WorkbenchView.Vehicle stock = menu.selected();
        boolean fresh = menu.fresh();
        boolean editable = menu.configurable();
        if (zone >= stock.channels()) {
            zone = 0;
        }
        var paint = menu.paint();
        g.drawString(font, title, 8, 4, GOLD, false);
        g.drawString(font, t("paint"), 181, 4, TEXT, false);
        var layout = menu.layout();
        var groups = menu.groups();
        for (int i = 0; i <= groups.size(); i++) {
            boolean mixed = i == groups.size();
            if (mixed != (layout != null)) {
                continue;
            }
            var group = mixed ? List.of(stock) : groups.get(i);
            if (!group.contains(stock)) {
                continue;
            }
            g.fill(7, 19, 171, 39, INK);
            var name = t("type." + i);
            g.drawString(font, name, 89 - font.width(name) / 2, 25, GOLD, false);
            if (editable) {
                for (int direction : new int[] {-1, 1}) {
                    int x = direction < 0 ? 7 : 151;
                    int first = fresh ? 0 : 3;
                    int candidate = i;
                    do {
                        candidate =
                                first
                                        + Math.floorMod(
                                                candidate - first + direction,
                                                groups.size() + 1 - first);
                    } while (candidate < groups.size()
                            && !groups.get(candidate).getFirst().available());
                    int next = candidate;
                    var hit =
                            new RunnableHit(
                                    x,
                                    19,
                                    20,
                                    20,
                                    () ->
                                            send(
                                                    next == groups.size()
                                                            ? WorkbenchView.MIX
                                                            : groups.get(next)
                                                                    .getFirst()
                                                                    .ordinal()));
                    hits.add(hit);
                    boolean hover = hit.has(a, b);
                    if (hover) {
                        hint = t("type." + next);
                    }
                    g.fill(x, 19, x + 20, 39, hover ? GOLD : GRAY);
                    for (int d = -4; d <= 4; d++) {
                        int px = x + 9 + direction * (2 - Math.abs(d));
                        g.fill(px, 29 + d, px + 2, 30 + d, hover ? INK : TEXT);
                    }
                }
            }
            if (mixed) {
                for (int k = 0; k < 4; k++) {
                    int x = 7 + 41 * k, index = k;

                    g.fill(x, 42, x + 40, 97, INK);
                    g.drawCenteredString(font, Integer.toString(k + 1), x + 20, 46, GOLD);
                    g.renderItem(menu.sectionIcon(k), x + 12, 57);
                    button(
                            g,
                            x,
                            77,
                            40,
                            18,
                            t("module." + layout.kind(k)),
                            false,
                            editable,
                            () -> send(WorkbenchView.CHANGE + index));
                    if (a >= x && a < x + 40 && b >= 42 && b < 97) {
                        hint = t(editable ? "cycle" : "module." + layout.kind(k));
                    }
                    if (editable) {
                        hits.add(
                                new RunnableHit(
                                        x, 42, 40, 35, () -> send(WorkbenchView.CHANGE + index)));
                    }
                }
                for (int k = 0; k < 2; k++) {
                    int half = k;
                    boolean same = layout.kind(k * 2) == layout.kind(k * 2 + 1);
                    button(
                            g,
                            7 + 82 * k,
                            100,
                            81,
                            14,
                            t(layout.joined(k) ? "split" : "join"),
                            layout.joined(k),
                            editable && same,
                            () -> send(WorkbenchView.JOIN + half));
                    if (!same && a >= 7 + 82 * k && a < 88 + 82 * k && b >= 100 && b < 114) {
                        hint = t("same");
                    }
                }
            } else if (group.size() == 1) {
                var seats = t("seats." + i);
                g.drawString(font, seats, 89 - font.width(seats) / 2, 103, TEXT, false);
            } else {
                int w = 165 / group.size();
                for (int k = 0; k < group.size(); k++) {
                    var s = group.get(k);
                    var label = group.size() == 2 ? t("cab." + k) : t("sections." + k);
                    button(
                            g,
                            7 + w * k,
                            100,
                            w - 2,
                            14,
                            label,
                            stock == s,
                            editable,
                            () -> send(s.ordinal()));
                }
            }
            break;
        }
        if (stock.channels() < 5) {
            inside = false;
        }
        if (layout == null) {
            preview(g, stock, paint, inside, menu.straight(), 7, 42, 164, 55);
        }
        if (editable && layout != null && !layout.mixed() && layout.joined(0)) {
            int whole = menu.wholeButton(layout.kind(0));
            button(g, 110, 119, 61, 15, t("whole"), false, true, () -> send(whole));
        }
        if (stock.channels() == 5) {
            button(
                    g,
                    118,
                    119,
                    53,
                    15,
                    t(inside ? "outside" : "inside"),
                    inside,
                    true,
                    () -> inside = !inside);
        }
        g.drawString(font, fresh ? t("new") : t("modify"), 31, 123, TEXT, false);
        if (a >= (fresh ? 8 : 28) && a < 108 && b >= 118 && b < 136) {
            hint = t(fresh ? "insert" : editable ? "change.hint" : "paint.hint");
        }
        for (int i = 0; i < stock.channels(); i++) {
            int y = 19 + i * 15, j = i;
            button(
                    g,
                    180,
                    y,
                    128,
                    14,
                    t("zone." + i),
                    zone == i,
                    true,
                    () -> {
                        zone = j;
                        inside = j == 4;
                    });
            g.fill(295, y + 2, 306, y + 12, TrainColors.rgb(i, paint.color(i)));
        }
        if (stock.cargo()) {
            button(
                    g,
                    180,
                    79,
                    63,
                    14,
                    t("ends.slope"),
                    !menu.straight(),
                    editable,
                    () -> send(WorkbenchView.SLOPE));
            button(
                    g,
                    245,
                    79,
                    63,
                    14,
                    t("ends.flat"),
                    menu.straight(),
                    editable,
                    () -> send(WorkbenchView.FLAT));
            if (a >= 180 && a < 308 && b >= 79 && b < 93) {
                hint = t(a < 244 ? "ends.slope.hint" : "ends.flat.hint");
            }
        }
        for (int i = 0; i < 16; i++) {
            int x = 180 + (i % 8) * 16, y = 98 + (i / 8) * 16;
            var dye = DyeColor.byId(i);
            if (paint.color(zone) == dye) {
                g.fill(x - 1, y - 1, x + 15, y + 15, 0xffffffff);
            }
            g.fill(x, y, x + 14, y + 14, TrainColors.rgb(zone, dye));
            var hit = new RunnableHit(x, y, 14, 14, () -> send(16 + zone * 16 + dye.getId()));
            hits.add(hit);
            if (hit.has(a, b)) {
                hint = Component.translatable("color.minecraft." + dye.getName());
            }
        }
        button(g, 258, 1, 50, 14, t("reset"), false, true, () -> send(WorkbenchView.RESET));
        for (int i = 0; i < menu.paletteCount(); i++) {
            int x = 180 + 26 * i, preset = i;
            for (int j = 0; j < 3; j++) {
                g.fill(x + 8 * j, 133, x + 8 * j + 8, 145, TrainColors.rgb(j, menu.preset(i, j)));
            }
            var hit = new RunnableHit(x, 132, 24, 14, () -> send(WorkbenchView.PRESET + preset));
            hits.add(hit);
            if (hit.has(a, b)) {
                hint = t("preset");
            }
        }
        var bill = menu.preview();
        var status = menu.status();
        var message =
                status == WorkbenchView.Status.NONE
                        ? t(menu.wired() ? "parts.wired" : "parts")
                        : t("me." + status.name().toLowerCase(Locale.ROOT));
        g.drawString(
                font, message, 180, 152, status == WorkbenchView.Status.NONE ? TEXT : GOLD, false);
        g.drawString(font, t("inventory"), 9, 137, 0xffb7c8ce, false);
        if (menu.wired() && a >= 180 && a < 308 && b >= 149 && b < 163) {
            hint = t("wired.hint");
        }
        int columns = Math.max(7, Math.ceilDiv(bill.parts().size(), 2));
        float scale = 7f / columns;
        g.pose().pushPose();
        g.pose().translate(181, 164, 0);
        g.pose().scale(scale, scale, 1);
        for (int i = 0; i < bill.parts().size(); i++) {
            int x = i % columns * 18, y = i / columns * 18;
            var part = bill.parts().get(i);
            var options = part.ingredient().getItems();
            if (options.length == 0) {
                continue;
            }
            var stack = options[(int) ((minecraft.level.getGameTime() / 30) % options.length)];
            g.fill(
                    x,
                    y,
                    x + 16,
                    y + 16,
                    bill.have().get(i) >= part.count() || minecraft.player.isCreative()
                            ? 0xff335b51
                            : 0xff783b37);
            g.renderItem(stack, x, y);
            if (part.count() >= 100) {
                String number = Integer.toString(part.count());
                g.pose().pushPose();
                g.pose().translate(x + 16, y + 10, 210);
                g.pose().scale(.75f, .75f, 1);
                g.drawString(font, number, -font.width(number), 0, 0xffffffff, true);
                g.pose().popPose();
            } else if (part.count() > 1) {
                g.renderItemDecorations(font, stack, x, y, Integer.toString(part.count()));
            }
            if ((a - 181) / scale >= x
                    && (a - 181) / scale < x + 16
                    && (b - 164) / scale >= y
                    && (b - 164) / scale < y + 16) {
                hint =
                        Component.translatable(
                                        "tsutrains.amount",
                                        stack.getHoverName(),
                                        bill.have().get(i),
                                        part.count())
                                .append(
                                        menu.wired()
                                                ? Component.translatable(
                                                        "tsutrains.wired.count", menu.wiredCount(i))
                                                : Component.empty());
            }
        }
        g.pose().popPose();
        boolean wireless = menu.wireless();
        button(
                g,
                180,
                205,
                wireless ? 96 : 128,
                18,
                t(fresh ? "build" : editable ? "apply" : "repaint"),
                bill.ready(),
                bill.ready(),
                () -> send(WorkbenchView.BUILD));
        if (!bill.ready() && a >= 180 && a < (wireless ? 276 : 308) && b >= 205 && b < 223) {
            hint =
                    t(
                            !menu.getCarried().isEmpty()
                                    ? "blocked.cursor"
                                    : bill.parts().isEmpty()
                                            ? "blocked.unchanged"
                                            : "blocked.parts");
        }
        if (!wireless) {
            return;
        }
        boolean request = !bill.parts().isEmpty() && menu.getCarried().isEmpty();
        button(g, 280, 205, 28, 18, t("me"), false, request, () -> send(WorkbenchView.ME));
        if (a >= 280 && a < 308 && b >= 205 && b < 223) {
            hint = t(status == WorkbenchView.Status.TERMINAL ? "me.enable" : "me.hint");
        }
    }

    public static void preview(
            GuiGraphics g,
            WorkbenchView.Vehicle stock,
            WorkbenchView.Paint paint,
            boolean inside,
            boolean straight,
            int x,
            int y,
            int width,
            int height) {
        String path =
                "textures/gui/workbench/"
                        + stock.id()
                        + (straight ? "_straight" : "")
                        + (inside ? "_inside" : "");
        RenderSystem.enableBlend();
        for (int layer = 0; layer < 6; layer++) {
            int color = layer == 5 ? 0xffffffff : TrainColors.rgb(layer, paint.color(layer));
            g.setColor(
                    ((color >> 16) & 255) / 255f,
                    ((color >> 8) & 255) / 255f,
                    (color & 255) / 255f,
                    1);
            g.blit(
                    ResourceLocation.fromNamespaceAndPath("tsutrains", path + layer + ".png"),
                    x,
                    y,
                    width,
                    height,
                    0f,
                    0f,
                    656,
                    220,
                    656,
                    220);
        }
        g.setColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
    }
}
