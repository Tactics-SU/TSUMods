package dk.blueprint;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import java.util.function.BooleanSupplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

final class RadialButton extends Button {
    boolean selected, primary;
    String caption;
    BooleanSupplier lit = () -> selected;
    ResourceLocation texture;
    ItemStack item;
    PanelIcon symbol;
    String label;
    String hint;


    RadialButton(int x, int y, int width, Component text, OnPress click) {
        super(x, y, width, 18, text, click, DEFAULT_NARRATION);
    }

    boolean toggle;
    int menuWidth;

    private int captionWidth(int screen) {
        if (caption == null || screen < 470) return 0;
        return Math.clamp((getX() < screen / 2 ? getX() : screen - getX() - getWidth()) - 5, 0, 115);
    }

    private boolean captionHit(double mx, double my) {
        if (caption == null || !visible || !active) return false;
        int screen = menuWidth;
        int w = captionWidth(screen);
        int start = getX() < screen / 2 ? getX() - w : getX() + getWidth();
        return mx >= start && mx < start + w && my >= getY() + 4 && my < getY() + 28;
    }

    @Override public boolean isMouseOver(double x, double y) {
        return super.isMouseOver(x, y) || captionHit(x, y);
    }

    @Override protected boolean clicked(double x, double y) {
        return super.clicked(x, y) || captionHit(x, y);
    }

    @Override public void renderWidget(GuiGraphics g, int mx, int my, float tick) {
        int x = getX(), y = getY();
        boolean hover = active && (isHoveredOrFocused() || captionHit(mx, my)), on = lit.getAsBoolean();
        int fill = !active ? 0xff162736 : hover ? 0xff365b72 : on ? 0xff234b63 : 0xff20374a;
        int color = !active ? 0xff8397a7 : on ? 0xff9fe0ff : 0xffeef6fa;
        if (primary) {
            fill = hover ? 0xffb5edff : 0xff75d6ff;
            color = 0xff0a1c2a;
        }
        var font = Minecraft.getInstance().font;
        int screen = menuWidth;
        boolean compact = caption != null && screen < 470;
        if (caption != null && !compact) {
            boolean left = x < screen / 2;
            int w = captionWidth(screen);
            int a = left ? x - w : x + width;
            g.fill(a, y + 4, a + w, y + 28, fill);
            g.renderOutline(a, y + 4, w, 24, hover || on ? 0xff75d6ff : 0xff527084);
            int available = w - (toggle ? 22 : 10);
            float scale = Math.min(1f, (float) available / Math.max(1, font.width(caption)));
            g.pose().pushPose();
            g.pose().translate(left ? a + w - 5 - font.width(caption) * scale : a + 5, y + 16 - 4 * scale, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, caption, 0, 0, color);
            g.pose().popPose();
            if (toggle) {
                int mark = left ? a + 5 : a + w - 15;
                g.renderOutline(mark, y + 11, 10, 10, on ? 0xff81ebbf : 0xffa3b8c5);
                if (on) UiFrame.tick(g, mark + 1, y + 12, 0xff81ebbf);
            }
        }
        g.fill(x, y, x + width, y + height, fill);
        g.renderOutline(x, y, width, height, hover || on ? 0xff75d6ff : 0xff638299);
        if (compact && toggle) g.fill(x + 2, y + 2, x + 6, y + 6, on ? 0xff81ebbf : 0xff8493a3);
        if (compact) {
            float factor = Math.min(.86f, 28f / Math.max(1, font.width(caption)));
            g.pose().pushPose();
            g.pose().translate(x + width / 2, y + 22, 0);
            g.pose().scale(factor, factor, 1);
            g.drawCenteredString(font, caption, 0, 0, color);
            g.pose().popPose();
        }
        if (texture != null) {
            int side = compact ? 17 : 22;
            g.blit(texture, x + (width - side) / 2, y + (compact ? 3 : 5), 0, 0, side, side, side, side);
            return;
        }
        if (symbol != null) {
            int scale = !compact && Math.min(width, height) >= 32 ? 2 : 1;
            g.pose().pushPose();
            g.pose().translate(x + (width - 11 * scale) / 2, y + ((compact ? 22 : height) - 11 * scale) / 2, 0);
            g.pose().scale(scale, scale, 1);
            symbol.draw(g, 0, 0, symbol == PanelIcon.FOLDER ? 0xffffd074 : color);
            g.pose().popPose();
            return;
        }
        String text = label == null ? getMessage().getString() : label;
        int inset = item == null ? 0 : 16;
        text = font.plainSubstrByWidth(text, Math.max(0, width - inset - 3));
        int left = x + (width - inset - font.width(text)) / 2;
        int top = y + (compact ? 11 : height / 2);
        if (item != null) g.renderItem(item, left, top - 8);
        if (!text.isEmpty()) g.drawString(font, text, left + inset, top - 4, color, !primary);
    }
}
