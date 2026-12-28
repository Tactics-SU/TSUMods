package dk.blueprint;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Геометрия общая для колёс одного размера. Действия и иконки принадлежат экрану. */
final class ShapeWheel {
    record Entry(String name, String hint, ResourceLocation texture, PanelIcon symbol, Runnable action) {}
    private final WheelGeometry geometry;
    final List<Entry> shapes;
    private final int cx, cy;

    ShapeWheel(int x, int y, int radius, List<Entry> entries) {
        cx = x;
        cy = y;
        shapes = List.copyOf(entries);
        geometry = WheelGeometry.get(radius, shapes.size());
    }

    int hit(double x, double y) {
        return geometry.sector(x - cx, y - cy);
    }

    void draw(GuiGraphics g, int selected, int hover) {
        for (var line : geometry.hub)
            g.fill(cx + line.x(), cy + line.y(), cx + line.endX(), cy + line.endY(), line.color());
        for (var run : geometry.runs) {
            boolean on = run.sector() == selected, hot = run.sector() == hover;
            int color = run.border() ? (on || hot ? 0xff75d6ff : 0xff638299)
                    : hot ? 0xff365b72 : on ? 0xff234b63 : 0xff20374a;
            g.fill(cx + run.x(), cy + run.y(), cx + run.end(), cy + run.y() + 1, color);
        }
        int size = geometry.iconSize;
        for (int i = 0; i < shapes.size(); i++) {
            var entry = shapes.get(i);
            var point = geometry.icons.get(i);
            int x = cx + point.x(), y = cy + point.y();
            if (entry.symbol == null) {
                g.blit(entry.texture, x - size / 2, y - size / 2, 0, 0, size, size, size, size);
            } else {
                g.pose().pushPose();
                g.pose().translate(x - 11, y - 11, 0);
                g.pose().scale(2, 2, 1);
                entry.symbol.draw(g, 0, 0, entry.symbol == PanelIcon.DOWN ? 0xffffce82
                        : entry.symbol == PanelIcon.UPHILL ? 0xff80e6cf : 0xffeef6fa);
                g.pose().popPose();
            }
        }
    }
}
