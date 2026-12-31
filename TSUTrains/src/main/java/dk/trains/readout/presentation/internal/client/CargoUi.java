package dk.trains.readout.presentation.internal.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/** Shared cargo readout. Exact counts remain available in the tooltip. */
public final class CargoUi {
    public static final int GOLD = 0xffffb44c,
            OVER = 0xffff9a88,
            TEXT = 0xffedf2f2,
            INK = 0xff121c22,
            TEAL = 0xff12646b;

    static String count(int n) {
        return String.format(Locale.ROOT, "%,d", n).replace(',', ' ');
    }

    static void number(
            GuiGraphics g, Font font, int n, int limit, int x, int y, boolean denominator) {
        String label = (denominator ? "/ " : "") + count(n);
        float scale = Math.min(1f, 50f / font.width(label));
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawCenteredString(font, label, 0, 0, denominator ? 0xffc7dadf : n > limit ? OVER : TEXT);
        g.pose().popPose();
    }

    public static Component amount(int n, int limit) {
        var label = Component.literal(count(n) + " / " + count(limit));
        if (n > limit) {
            label.append(" · ")
                    .append(
                            Component.translatable("tsutrains.overlimit")
                                    .withColor(OVER & 0xffffff));
        }
        return label;
    }
}
