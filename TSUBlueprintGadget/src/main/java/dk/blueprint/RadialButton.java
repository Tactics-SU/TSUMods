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

    @Override public void renderWidget(GuiGraphics g, int mx, int my, float tick) {
        int x = getX(), y = getY();
        boolean hover = active && isHoveredOrFocused(), on = lit.getAsBoolean();
        int fill = !active ? 0xff162736 : hover ? 0xff365b72 : on ? 0xff234b63 : 0xff20374a;
        int color = !active ? 0xff8397a7 : on ? 0xff9fe0ff : 0xffeef6fa;
        if (primary) {
            fill = hover ? 0xffb5edff : 0xff75d6ff;
            color = 0xff0a1c2a;
        }
        var font = Minecraft.getInstance().font;
        int screen = Minecraft.getInstance().getWindow().getGuiScaledWidth();
        boolean compact = caption != null && screen < 470;
        if (caption != null && !compact) {
            boolean left = x < screen / 2;
            int w = Math.min(94, (left ? x : screen - x - width) - 5);
            String name = font.plainSubstrByWidth(caption, w - 8);
            int a = left ? x - w : x + width;
            g.fill(a, y + 6, a + w, y + 26, 0xe5162736);
            g.drawString(font, name, left ? x - 5 - font.width(name) : a + 5, y + 12, color);
        }
        g.fill(x, y, x + width, y + height, fill);
        g.renderOutline(x, y, width, height, hover || on ? 0xff75d6ff : 0xff638299);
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
