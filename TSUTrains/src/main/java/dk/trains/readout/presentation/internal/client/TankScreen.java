package dk.trains.readout.presentation.internal.client;

import dk.trains.readout.domain.FillBar;
import dk.trains.readout.presentation.internal.SectionView;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;

public final class TankScreen<M extends AbstractContainerMenu & SectionView.Tanks>
        extends AbstractContainerScreen<M> {
    public TankScreen(M menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 254;
        imageHeight = 218;
    }

    private int center(int i) {
        return 127 + (2 * i - menu.sectionCount() + 1) * 30;
    }

    private int arrowCenter(int i) {
        return menu.getSlot(i).x + (i == 0 ? -10 : 25);
    }

    private int tankAt(double x, double y) {
        if (y - topPos >= 30 && y - topPos < 76) {
            for (int i = 0; i < menu.sectionCount(); i++) {
                if (Math.abs(x - leftPos - center(i)) < 28) {
                    return i;
                }
            }
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        int i = tankAt(x, y);
        if (button == 0 && i >= 0) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, i);
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public void render(GuiGraphics g, int x, int y, float partial) {
        super.render(g, x, y, partial);
        renderTooltip(g, x, y);
        for (int s = 0; s < 2; s++) {
            var slot = menu.getSlot(s);
            int cx = leftPos + arrowCenter(s);
            if (Math.abs(x - cx) <= 6 && y >= topPos + slot.y && y < topPos + slot.y + 16) {
                g.renderTooltip(
                        font,
                        Component.translatable(
                                s == 0 ? "menu.tsutrains.fill" : "menu.tsutrains.drain"),
                        x,
                        y);
            }
        }
        int i = tankAt(x, y);
        if (i >= 0) {
            var fluid = menu.fluid(i);
            var name =
                    fluid.isEmpty()
                            ? Component.translatable("menu.tsutrains.empty")
                            : fluid.getHoverName();
            g.renderTooltip(
                    font,
                    name.copy()
                            .append("  ")
                            .append(CargoUi.amount(fluid.getAmount(), menu.capacity(i))),
                    x,
                    y);
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        int x = leftPos, y = topPos;
        g.fill(x - 2, y - 2, x + 256, y + 220, CargoUi.INK);
        g.fill(x, y, x + 254, y + 218, 0xff25333a);
        g.fill(x, y, x + 254, y + 25, CargoUi.TEAL);
        g.fill(x, y + 24, x + 254, y + 26, 0xffefa041);
        for (int i = 0; i < menu.sectionCount(); i++) {
            int cx = x + center(i);
            boolean selected = i == menu.selectedSection();
            g.fill(cx - 28, y + 30, cx + 28, y + 76, selected ? 0xff42777c : 0xff405059);
            g.fill(cx - 28, y + 30, cx + 28, y + 32, selected ? CargoUi.GOLD : 0xff748c92);
            g.fill(cx - 9, y + 34, cx + 9, y + 52, 0xff142127);
            var fluid = menu.fluid(i);
            if (!fluid.isEmpty()) {
                var ext = IClientFluidTypeExtensions.of(fluid.getFluid());
                var texture = ext.getStillTexture(fluid);
                if (texture != null) {
                    var sprite =
                            minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(texture);
                    int tint = ext.getTintColor(fluid);
                    g.blit(
                            cx - 8,
                            y + 35,
                            0,
                            16,
                            16,
                            sprite,
                            ((tint >> 16) & 255) / 255f,
                            ((tint >> 8) & 255) / 255f,
                            (tint & 255) / 255f,
                            1);
                }
            }
            int filled = FillBar.gauge(menu.amount(i), menu.capacity(i), 46);
            g.fill(cx - 23, y + 67, cx + 23, y + 71, 0xff182126);
            g.fill(cx - 23, y + 67, cx - 23 + filled, y + 71, 0xff72dfef);
        }
        for (var slot : menu.slots) {
            g.fill(x + slot.x - 1, y + slot.y - 1, x + slot.x + 17, y + slot.y + 17, 0xff72838a);
            g.fill(x + slot.x - 1, y + slot.y - 1, x + slot.x + 16, y + slot.y + 16, 0xff142127);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font, title.copy().append("  ·  mB"), 8, 9, 0xffffffff);
        var selected =
                Component.translatable("menu.tsutrains.tank", menu.label(menu.selectedSection()));
        g.drawString(font, selected, 245 - font.width(selected), 9, 0xffffda96);
        for (int i = 0; i < menu.sectionCount(); i++) {
            int cx = center(i);
            g.drawString(font, menu.label(i), cx - 23, 36, 0xfff8d08b);
            CargoUi.number(g, font, menu.amount(i), menu.capacity(i), cx, 55, false);
        }
        for (int i = 0; i < 2; i++) {
            var slot = menu.getSlot(i);
            int cx = arrowCenter(i);
            int tip = slot.y + (i == 0 ? 2 : 13);
            int step = i == 0 ? 1 : -1;
            int color = i == 0 ? 0xff72dfef : CargoUi.GOLD;
            for (int r = 0; r < 12; r++) {
                int y = tip + step * r;
                int radius = r < 5 ? r : 1;
                g.fill(cx - radius, y, cx + radius + 1, y + 1, color);
            }
        }
        g.drawString(font, playerInventoryTitle, 38, 120, 0xffd0dedf);
    }
}
