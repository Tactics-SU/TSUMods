package dk.blueprint;

import net.minecraft.client.gui.GuiGraphics;
import static dk.blueprint.UiFrame.tr;
import static dk.blueprint.PreviewSelection.Cell;

/** Общие обозначения редактора и просмотра слоя. */
final class CellLegend {
    static String action(Cell result, boolean excavate) {
        return tr(switch (result) {
            case SKIP -> "keepWorld";
            case AIR -> excavate ? "clearWorld" : "keepAir";
            case BLOCK -> excavate ? "replaceWorld" : "buildWorld";
            case FILL -> "fillHint";
            case OCCUPIED -> excavate ? "occupiedHint" : "occupiedOff";
        });
    }

    static void mark(GuiGraphics g, int x, int y, int w, int h, Cell result, boolean excavate) {
        if (result != Cell.AIR && result != Cell.SKIP) return;
        boolean skip = result == Cell.SKIP;
        g.fill(x, y, x + w, y + h, skip ? 0xff34323c : excavate ? 0xff164967 : 0xff213749);
        int size = Math.min(w, h);
        if (size < 4) {
            // At overview zoom use physical pixels instead of dropping the symbols.
            int scale = Math.max(1, (int) net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale());
            int n = size * scale;
            if (n < 2) return;
            var pose = g.pose();
            pose.pushPose();
            pose.translate(x, y, 0);
            pose.scale(1f / scale, 1f / scale, 1);
            if (skip) {
                for (int i = 0; i < n; i++) g.fill(i, n - i - 1, i + 1, n - i, 0xffc7c3ca);
            } else g.fill(n / 2, n / 2, n / 2 + 1, n / 2 + 1, 0xffa4eeff);
            pose.popPose();
            return;
        }
        if (skip) {
            int steps = Math.min(size - 2, 10);
            for (int i = 0; i < steps; i++) {
                int a = 1 + (size - 2) * i / steps, b = 1 + (size - 2) * (i + 1) / steps;
                g.fill(x + a, y + size - b, x + b, y + size - a, 0xffaaa4ae);
            }
        } else {
            int d = Math.max(1, size / 5);
            int a = x + (w - d) / 2, b = y + (h - d) / 2;
            g.fill(a, b, a + d, b + d, excavate ? 0xffa4eeff : 0xff92acbf);
        }
    }

    // The top-right corner identifies why the original material is absent.
    static void reason(GuiGraphics g, int x, int y, int size, String reason) {
        if (reason.isEmpty() || size < 10) return;
        int a = x + size - 7;
        if (reason.equals("reasonType")) g.fill(a, y + 2, a + 5, y + 4, 0xffffce82);
        if (reason.equals("reasonPoint")) {
            for (int i = 0; i < 5; i++) {
                g.fill(a + i, y + 1 + i, a + i + 1, y + 2 + i, 0xffff9779);
                g.fill(a + i, y + 5 - i, a + i + 1, y + 6 - i, 0xffff9779);
            }
        }
    }

    static int draw(GuiGraphics g, UiFrame ui, int x, int y, int width, boolean excavate) {
        String[] keys = {"areaAir", "areaSkip", "legendBlock", "legendFill", "occupiedTool", "legendPartial"};
        String[] actions = {action(Cell.AIR, excavate), action(Cell.SKIP, excavate),
                action(Cell.BLOCK, excavate), action(Cell.FILL, excavate), action(Cell.OCCUPIED, excavate), tr("partialHint")};
        int total = 0;
        for (String key : keys) total += 17 + ui.font.width(tr(key));
        boolean full = width >= total + ui.font.width(actions[0]) + ui.font.width(actions[1])
                - ui.font.width(tr(keys[0])) - ui.font.width(tr(keys[1]));
        int origin = x, end = x + width;
        boolean wrap = width < total;
        if (wrap) {
            keys[3] = "compactFill";
            keys[4] = "tool.OCCUPIED";
            keys[5] = "compactPartial";
        }
        for (int i = 0; i < keys.length; i++) {
            if (wrap && i == 3) {
                x = origin;
                y += 14;
            }
            String label = full && i < 2 ? actions[i] : tr(keys[i]);
            int slot = Math.min(end - x, ui.font.width(label) + 17);
            if (i < 2) mark(g, x, y, 10, 10, i == 0 ? Cell.AIR : Cell.SKIP, excavate);
            else if (i == 2) {
                g.fill(x, y, x + 10, y + 10, 0xff8398a4);
                g.fill(x, y + 4, x + 10, y + 5, 0xff344859);
                g.fill(x + 3, y, x + 4, y + 4, 0xff344859);
                g.fill(x + 7, y + 5, x + 8, y + 10, 0xff344859);
            } else if (i == 3) {
                g.fill(x, y, x + 10, y + 10, 0xff8853b5);
                g.fill(x + 4, y + 2, x + 6, y + 8, -1);
                g.fill(x + 2, y + 4, x + 8, y + 6, -1);
            } else if (i == 4) {
                g.blit(FillMarker.LINING_ICON, x, y, 0, 0, 10, 10, 10, 10);
            } else g.renderOutline(x, y, 10, 10, 0xffffcc65);
            if (slot > 28) g.drawString(ui.font, ui.fit(label, slot - 14), x + 12, y + 1, 0xffe6f4ff);
            ui.hint(x, y, slot, tr(keys[i]) + "\n" + actions[i]);
            x += slot;
        }
        if (!full) {
            String state = tr(excavate ? "areaReplace" : "areaNoClear");
            if (ui.font.width(state) + 2 <= end - x)
                g.drawString(ui.font, state, x + 2, y + 1, excavate ? 0xff9fe0ff : 0xffffce82);
        }
        return wrap ? 28 : 14;
    }
}
