package dk.trains.wagon.infrastructure.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;

import dk.trains.readout.presentation.internal.client.CargoUi;
import dk.trains.wagon.infrastructure.CargoEngine;
import dk.trains.wagon.infrastructure.Livery;
import dk.trains.wagon.infrastructure.Stock;
import dk.trains.wagon.infrastructure.Works;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.DyeColor;
import net.neoforged.fml.ModList;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class WorksScreen extends AbstractContainerScreen<Works.Menu> {
    static final Stock[][] GROUPS = {
        {Stock.FRONT_DIESEL, Stock.DIESEL},
        {Stock.COACH},
        {Stock.TRAM},
        {Stock.BOXCAR, Stock.BOX_TWIN, Stock.BOX_QUAD},
        {Stock.TANKER, Stock.TWIN, Stock.QUAD},
        {Stock.BATTERY, Stock.BATTERY_TWIN, Stock.BATTERY_QUAD},
        {Stock.GOODS, Stock.GOODS_TWIN, Stock.GOODS_QUAD}
    };
    static final int GOLD = CargoUi.GOLD, INK = CargoUi.INK, GRAY = 0xff32424b, TEXT = CargoUi.TEXT;
    final List<RunnableHit> hits = new ArrayList<>();

    record RunnableHit(int x, int y, int w, int h, Runnable run) {
        boolean has(double a, double b) {
            return a >= x && a < x + w && b >= y && b < y + h;
        }
    }

    int zone;
    public boolean inside;
    Component hint;

    public WorksScreen(Works.Menu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 316;
        imageHeight = 232;
    }

    private Component t(String key) {
        return Component.translatable("tsutrains." + key);
    }

    private void send(int id) {
        if (id != Works.Menu.ME
                && id != Works.Menu.BUILD
                && !menu.clickMenuButton(minecraft.player, id)) {
            return;
        }
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    private void pick(int x, int y) {
        String path =
                "textures/gui/workbench/"
                        + menu.selected().id
                        + (menu.straight() ? "_straight" : "")
                        + (inside ? "_inside" : "");
        for (int i = 0; i < Livery.channels(menu.selected()); i++) {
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
        Stock stock = menu.selected();
        boolean fresh = menu.input.isEmpty();
        boolean editable = menu.configurable();
        if (zone >= Livery.channels(stock)) {
            zone = 0;
        }
        var paint = menu.paint();
        g.drawString(font, title, 8, 4, GOLD, false);
        g.drawString(font, t("paint"), 181, 4, TEXT, false);
        var layout = menu.layout();
        for (int i = 0; i <= GROUPS.length; i++) {
            boolean mixed = i == GROUPS.length;
            if (mixed != (layout != null)) {
                continue;
            }
            Stock[] group = mixed ? new Stock[] {Stock.GOODS_QUAD} : GROUPS[i];
            if (!Arrays.asList(group).contains(stock)) {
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
                                                GROUPS.length + 1 - first);
                    } while (candidate < GROUPS.length && !GROUPS[candidate][0].available());
                    int next = candidate;
                    var hit =
                            new RunnableHit(
                                    x,
                                    19,
                                    20,
                                    20,
                                    () ->
                                            send(
                                                    next == GROUPS.length
                                                            ? Works.Menu.MIX
                                                            : GROUPS[next][0].ordinal()));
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
                    var type = layout.at(k);
                    g.fill(x, 42, x + 40, 97, INK);
                    g.drawCenteredString(font, Integer.toString(k + 1), x + 20, 46, GOLD);
                    g.renderItem(
                            CargoEngine.shape(
                                    type.item.get().getDefaultInstance(), menu.straight()),
                            x + 12,
                            57);
                    button(
                            g,
                            x,
                            77,
                            40,
                            18,
                            t("module." + layout.kind(k)),
                            false,
                            editable,
                            () -> send(Works.Menu.CHANGE + index));
                    if (a >= x && a < x + 40 && b >= 42 && b < 97) {
                        hint = t(editable ? "cycle" : "module." + layout.kind(k));
                    }
                    if (editable) {
                        hits.add(
                                new RunnableHit(
                                        x, 42, 40, 35, () -> send(Works.Menu.CHANGE + index)));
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
                            () -> send(Works.Menu.JOIN + half));
                    if (!same && a >= 7 + 82 * k && a < 88 + 82 * k && b >= 100 && b < 114) {
                        hint = t("same");
                    }
                }
            } else if (group.length == 1) {
                var seats = t("seats." + i);
                g.drawString(font, seats, 89 - font.width(seats) / 2, 103, TEXT, false);
            } else {
                int w = 165 / group.length;
                for (int k = 0; k < group.length; k++) {
                    Stock s = group[k];
                    var label = group.length == 2 ? t("cab." + k) : t("sections." + k);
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
        if (Livery.channels(stock) < 5) {
            inside = false;
        }
        if (layout == null) {
            preview(g, stock, paint, inside, menu.straight(), 7, 42, 164, 55);
        }
        if (editable && layout != null && !layout.mixed() && layout.joined(0)) {
            var whole =
                    switch (layout.kind(0)) {
                        case 0 -> Stock.TANKER;
                        case 1 -> Stock.BOXCAR;
                        case 2 -> Stock.GOODS;
                        default -> Stock.BATTERY;
                    };
            button(g, 110, 119, 61, 15, t("whole"), false, true, () -> send(whole.ordinal()));
        }
        if (Livery.channels(stock) == 5) {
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
        for (int i = 0; i < Livery.channels(stock); i++) {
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
            g.fill(295, y + 2, 306, y + 12, PaintModels.rgb(i, paint.color(i)));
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
                    () -> send(Works.Menu.SLOPE));
            button(
                    g,
                    245,
                    79,
                    63,
                    14,
                    t("ends.flat"),
                    menu.straight(),
                    editable,
                    () -> send(Works.Menu.FLAT));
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
            g.fill(x, y, x + 14, y + 14, PaintModels.rgb(zone, dye));
            var hit = new RunnableHit(x, y, 14, 14, () -> send(16 + zone * 16 + dye.getId()));
            hits.add(hit);
            if (hit.has(a, b)) {
                hint = Component.translatable("color.minecraft." + dye.getName());
            }
        }
        button(g, 258, 1, 50, 14, t("reset"), false, true, () -> send(Works.Menu.RESET));
        for (int i = 0; i < Works.Menu.PALETTES.length; i++) {
            int x = 180 + 26 * i, preset = i;
            for (int j = 0; j < 3; j++) {
                g.fill(
                        x + 8 * j,
                        133,
                        x + 8 * j + 8,
                        145,
                        PaintModels.rgb(j, DyeColor.byId(Works.Menu.PALETTES[i][j])));
            }
            var hit = new RunnableHit(x, 132, 24, 14, () -> send(Works.Menu.PRESET + preset));
            hits.add(hit);
            if (hit.has(a, b)) {
                hint = t("preset");
            }
        }
        var bill = menu.preview();
        var status = menu.status();
        var message =
                status == Works.Menu.Status.NONE
                        ? t(menu.wired() ? "parts.wired" : "parts")
                        : t("me." + status.name().toLowerCase(Locale.ROOT));
        g.drawString(
                font, message, 180, 152, status == Works.Menu.Status.NONE ? TEXT : GOLD, false);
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
        boolean wireless = Works.Menu.hasMe() && ModList.get().isLoaded("ae2wtlib");
        button(
                g,
                180,
                205,
                wireless ? 96 : 128,
                18,
                t(fresh ? "build" : editable ? "apply" : "repaint"),
                bill.ready(),
                bill.ready(),
                () -> send(Works.Menu.BUILD));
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
        button(g, 280, 205, 28, 18, t("me"), false, request, () -> send(Works.Menu.ME));
        if (a >= 280 && a < 308 && b >= 205 && b < 223) {
            hint = t(status == Works.Menu.Status.TERMINAL ? "me.enable" : "me.hint");
        }
    }

    static void preview(
            GuiGraphics g,
            Stock stock,
            Livery paint,
            boolean inside,
            boolean straight,
            int x,
            int y,
            int width,
            int height) {
        String path =
                "textures/gui/workbench/"
                        + stock.id
                        + (straight ? "_straight" : "")
                        + (inside ? "_inside" : "");
        RenderSystem.enableBlend();
        for (int layer = 0; layer < 6; layer++) {
            int color = layer == 5 ? 0xffffffff : PaintModels.rgb(layer, paint.color(layer));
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
