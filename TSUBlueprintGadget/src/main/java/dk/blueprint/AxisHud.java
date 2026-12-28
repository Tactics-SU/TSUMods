package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.VectorHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

final class AxisHud {
    private static final String[] AXES = {"X", "Y", "Z"};

    static void hud(GuiGraphics g) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;
        var stack = BaseGadget.getGadget(mc.player);
        var locks = AxisLocks.read(stack);
        if (locks.mask() == 0) return;
        var pos = locks.point();
        var text = new StringBuilder();
        for (int i = 0; i < 3; i++) if ((locks.mask() & 1 << i) != 0) {
            if (!text.isEmpty()) text.append("  ");
            text.append(AXES[i]).append(' ').append(i == 0 ? pos.getX() : i == 1 ? pos.getY() : pos.getZ());
        }
        int x = g.guiWidth() / 2, y = g.guiHeight() / 2 + 17, w = mc.font.width(text.toString());
        int left = x - (w + 13) / 2;
        g.fill(left - 4, y - 3, left + w + 17, y + 11, 0xbd0a1722);
        var anchor = GadgetNBT.getAnchorPos(stack);
        var hit = anchor.equals(GadgetNBT.nullPos) ? VectorHelper.getLookingAt(mc.player, stack).getBlockPos() : anchor;
        int color = locks.reachable(mc.player, stack, locks.apply(hit.above().offset(GadgetNBT.getRelativePaste(stack))))
                ? 0xff78ffd1 : 0xffff9371;
        g.renderOutline(left + 2, y - 1, 5, 6, color);
        g.fill(left, y + 3, left + 9, y + 9, color);
        g.fill(left + 4, y + 5, left + 5, y + 8, 0xff112131);
        g.drawString(mc.font, text.toString(), left + 13, y, color);
    }
}
