package dk.trains.readout.presentation.internal.client;

import dk.trains.readout.domain.FillBar;
import dk.trains.readout.presentation.internal.SectionView;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

public final class BinScreen<M extends AbstractContainerMenu & SectionView>
        extends AbstractContainerScreen<M> {
    public BinScreen(M menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 254;
        imageHeight = 196;
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float partial) {
        super.render(g, x, y, partial);
        renderTooltip(g, x, y);
        for (int i = 0; i < menu.sectionCount(); i++) {
            int cx = leftPos + menu.getSlot(i).x + 8;
            if (Math.abs(x - cx) < 28 && y >= topPos + 58 && y < topPos + 88) {
                g.renderTooltip(font, CargoUi.amount(menu.amount(i), menu.capacity(i)), x, y);
            }
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        int x = leftPos, y = topPos;
        g.fill(x - 2, y - 2, x + 256, y + 198, CargoUi.INK);
        g.fill(x, y, x + 254, y + 196, 0xff25333a);
        g.fill(x, y, x + 254, y + 25, CargoUi.TEAL);
        g.fill(x, y + 24, x + 254, y + 26, 0xffefa041);
        for (int i = 0; i < menu.sectionCount(); i++) {
            int cx = x + menu.getSlot(i).x + 8;
            boolean selected = i == menu.selectedSection();
            g.fill(cx - 28, y + 31, cx + 28, y + 89, selected ? 0xff42777c : 0xff405059);
            g.fill(cx - 28, y + 31, cx + 28, y + 33, selected ? CargoUi.GOLD : 0xff748c92);
            int filled = FillBar.gauge(menu.amount(i), menu.capacity(i), 46);
            g.fill(cx - 23, y + 81, cx + 23, y + 84, 0xff182126);
            g.fill(cx - 23, y + 81, cx - 23 + filled, y + 84, CargoUi.GOLD);
        }
        for (var slot : menu.slots) {
            g.fill(x + slot.x - 1, y + slot.y - 1, x + slot.x + 17, y + slot.y + 17, 0xff72838a);
            g.fill(x + slot.x - 1, y + slot.y - 1, x + slot.x + 16, y + slot.y + 16, 0xff142127);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font, title, 8, 9, 0xffffffff);
        g.drawString(font, playerInventoryTitle, 38, 98, 0xffd0dedf);
        for (int i = 0; i < menu.sectionCount(); i++) {
            int cx = menu.getSlot(i).x + 8;
            g.drawString(font, menu.label(i), cx - 23, 37, 0xfff8d08b);
            CargoUi.number(g, font, menu.amount(i), menu.capacity(i), cx, 60, false);
            CargoUi.number(g, font, menu.capacity(i), menu.capacity(i), cx, 71, true);
        }
    }
}
