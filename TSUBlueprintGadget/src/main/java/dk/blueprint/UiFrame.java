package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Общие элементы интерфейса. Области клика действуют только до следующего кадра. */
final class UiFrame {
    record Region(int x, int y, int w, int h, Runnable click, Runnable right) {
        boolean hit(double a, double b) {
            return a >= x && a < x + w && b >= y && b < y + h;
        }
    }

    final List<Region> regions = new ArrayList<>();
    private final List<Region> controls = new ArrayList<>();
    private int focus = -1;
    private String scope = "";

    void control(Region region) {
        regions.add(region);
        controls.add(region);
    }

    void resetFocus() { focus = -1; }

    void highlight(GuiGraphics g, String current) {
        if (!scope.equals(current) || focus >= controls.size()) resetFocus();
        scope = current;
        if (focus < 0) return;
        var r = controls.get(focus);
        g.pose().pushPose();
        g.pose().translate(0, 0, 600);
        g.renderOutline(r.x - 1, r.y - 1, r.w + 2, r.h + 2, 0xffffce72);
        g.pose().popPose();
    }

    boolean step(boolean backwards, boolean hasField) {
        if (controls.isEmpty()) return false;
        int next = focus < 0 ? (backwards ? controls.size() - 1 : 0) : focus + (backwards ? -1 : 1);
        if (hasField && (next < 0 || next >= controls.size())) {
            resetFocus();
            return false;
        }
        focus = Math.floorMod(next, controls.size());
        return true;
    }

    boolean activate(String current) {
        if (focus < 0 || focus >= controls.size() || !scope.equals(current)) return false;
        var r = controls.get(focus);
        resetFocus();
        r.click.run();
        return true;
    }

    final Font font;
    int mouseX, mouseY;
    String tip = "";
    boolean interactive;
    private Runnable placePivot;
    private String previousTip = "";
    private long showAfter;

    boolean showTip() {
        long now = net.minecraft.Util.getMillis();
        if (!tip.equals(previousTip)) {
            previousTip = tip;
            showAfter = now + 300;
        }
        return !tip.isEmpty() && (now >= showAfter || Screen.hasAltDown() || Screen.hasShiftDown());
    }

    UiFrame(Font font) {
        this.font = font;
    }

    void begin(int x, int y, boolean enabled) {
        clear();
        mouseX = x;
        mouseY = y;
        interactive = enabled;
    }

    void clear() {
        regions.clear();
        controls.clear();
        placePivot = null;
        tip = "";
    }

    boolean pivotAt(double x, double y) {
        if (placePivot == null || (int) x != mouseX || (int) y != mouseY) return false;
        placePivot.run();
        return true;
    }

    static void tick(GuiGraphics g, int x, int y, int color) {
        for (int i = 0; i < 3; i++) g.fill(x + i, y + 2 + i, x + i + 1, y + 4 + i, color);
        for (int i = 1; i <= 4; i++) g.fill(x + 2 + i, y + 4 - i, x + 3 + i, y + 6 - i, color);
    }

    static void scrollbar(GuiGraphics g, int x, int start, int end, int offset, int max, int visible) {
        if (max <= 0 || end <= start) return;
        int height = end - start;
        int size = Math.min(height, Math.max(8, height * visible / (visible + max)));
        int top = start + (height - size) * offset / max;
        g.fill(x, start, x + 2, end, 0xff294055);
        g.fill(x, top, x + 2, top + size, 0xff75d6ff);
    }

    static void pivotMark(GuiGraphics g, int x, int y) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(0, 0, 520);
        g.renderOutline(x - 5, y - 5, 11, 11, 0xff062c2d);
        g.renderOutline(x - 4, y - 4, 9, 9, 0xff42ffe0);
        g.fill(x - 2, y - 2, x + 3, y + 3, 0xff062c2d);
        g.fill(x - 1, y - 1, x + 2, y + 2, 0xffffffff);
        pose.popPose();
    }

    void bindGrid(PreviewSelection selection, net.minecraft.core.BlockPos pos) {
        long revision = selection.revision();
        placePivot = () -> {
            if (revision == selection.revision()) selection.setGridPivot(pos);
        };
        if (Screen.hasAltDown()) tip = pos.subtract(selection.min()).toShortString()
                + "\n" + tr("pivotHint");
    }

    void bindCell(PreviewSelection selection, StatePos target) {
        var pos = target.pos;
        boolean restore = selection.restoring();
        long revision = selection.revision();
        boolean isolated = !selection.focus().isEmpty();
        if (!restore) placePivot = () -> {
            if (revision == selection.revision()) selection.setPivot(target);
        };
        if (!isolated && !Screen.hasAltDown() && !(target instanceof FillCell)) return;
        tip =
                (target instanceof FillCell f ? tr(f.occupied ? "occupiedTool" : "fillTool") + " · " : "")
                        + target.state.getBlock().getName().getString()
                        + " ("
                        + pos.subtract(selection.min()).toShortString()
                        + ")"
                        + (restore ? "" : "\n" + tr("pivotHint"))
                        + (isolated ? "\n" + tr(restore ? "restoreCell" : "omit") : "");
        if (!isolated) return;
        regions.add(
                new Region(
                        mouseX,
                        mouseY,
                        1,
                        1,
                        () -> {
                            // Ответ сервера мог заменить модель между отрисовкой и кликом.
                            if (!Screen.hasShiftDown() || revision != selection.revision()) return;
                            if (restore) selection.restoreCell(target);
                            else selection.omit(target);
                        },
                        () -> {}));
    }

    static String tr(String key) {
        return Component.translatable("bp." + key).getString();
    }

    static String layerLabel(int y, int count) {
        return Component.translatable("bp.layerNumber", y + 1, count).getString() + " · Y=" + y;
    }

    String fit(String text, int w) {
        return font.width(text) <= w
                ? text
                : font.plainSubstrByWidth(text, w - font.width("…")) + "…";
    }

    List<String> wrap(String text, int w, int limit) {
        var lines = new ArrayList<String>();
        while (!text.isEmpty()) {
            if (lines.size() == limit - 1) {
                lines.add(fit(text, w));
                break;
            }
            String part = font.plainSubstrByWidth(text, w);
            if (part.length() < text.length()
                    && part.lastIndexOf(' ') > 0
                    && text.charAt(part.length()) != ' ')
                part = part.substring(0, part.lastIndexOf(' '));
            if (part.isEmpty()) break;
            lines.add(part);
            text = text.substring(part.length()).stripLeading();
        }
        return lines;
    }

    void button(GuiGraphics g, int a, int c, int w, String label, Runnable action) {
        button(g, a, c, w, label, action, false);
    }

    void tab(GuiGraphics g, int x, int y, int w, String label, PanelIcon icon,
            boolean selected, Runnable action) {
        var region = new Region(x, y, w, 18, action, () -> {});
        control(region);
        boolean hover = region.hit(mouseX, mouseY);
        g.fill(x, y, x + w, y + 18, hover ? 0xff365b72 : selected ? 0xff234b63 : 0xff20374a);
        g.renderOutline(x, y, w, 18, selected || hover ? 0xff75d6ff : 0xff638299);
        int color = selected ? 0xff9fe0ff : 0xffeef6fa;
        int inset = icon == null ? 0 : 14;
        String text = fit(label, w - inset - 4);
        int start = x + (w - inset - font.width(text)) / 2;
        if (icon != null) icon.draw(g, start, y + 3, color);
        g.drawString(font, text, start + inset, y + 5, color);
        if (hover && !text.equals(label)) tip = label;
    }

    void hint(int x, int y, int width, String message) {
        if (mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + 16) tip = message;
    }

    void button(GuiGraphics g, int a, int c, int w, String label, Runnable action, boolean accent) {
        Region region = new Region(a, c, w, 16, action, () -> {});
        control(region);
        boolean hover = region.hit(mouseX, mouseY);
        g.fill(a, c, a + w, c + 16, accent ? (hover ? 0xffbbecff : 0xff75d6ff)
                : (hover ? 0xff365b72 : 0xff20374a));
        g.renderOutline(a, c, w, 16, hover || accent ? 0xffa8e7ff : 0xff799db4);
        String text = fit(label, w - 3);
        if (accent) g.drawString(font, text, a + (w - font.width(text)) / 2, c + 4, 0xff0a1c2a, false);
        else g.drawCenteredString(font, text, a + w / 2, c + 4, 0xfff0f7ff);
        if (hover && font.width(label) > w - 3) tip = label;
    }
}
