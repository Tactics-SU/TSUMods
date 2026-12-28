package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.common.network.data.CopyCoordsPayload;
import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.modes.Copy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Objects;

/** Changes stay local until the user applies both corners in one stock BG2 request. */
public final class BoundsScreen extends DirectionScreen {
    private static final String[] LABELS = {"left", "right", "far", "near", "top", "bottom"};
    private final ItemStack tool;
    final CopyBounds original;
    CopyBounds draft;
    private final RadialButton[] buttons = new RadialButton[12];
    private RadialButton apply;
    private int hovered = -1;

    BoundsScreen(ItemStack stack) {
        super(Component.translatable("bp.bounds"));
        tool = stack.copy();
        original = draft = new CopyBounds(GadgetNBT.getCopyStartPos(stack), GadgetNBT.getCopyEndPos(stack));
    }

    private static Component tr(String id) { return Component.translatable("bp.bounds." + id); }

    private boolean ready() {
        return !original.start().equals(GadgetNBT.nullPos) && !original.end().equals(GadgetNBT.nullPos);
    }

    private boolean current() {
        if (minecraft.player == null) return false;
        var held = BaseGadget.getGadget(minecraft.player);
        var key = BG2DataComponents.GADGET_UUID;
        return held.is(tool.getItem()) && Objects.equals(held.get(key), tool.get(key))
                && GadgetNBT.getMode(held) instanceof Copy
                && original.start().equals(GadgetNBT.getCopyStartPos(held))
                && original.end().equals(GadgetNBT.getCopyEndPos(held));
    }

    @Override public void tick() {
        if (!current()) onClose();
    }

    private int left() { return width / 2 - 146; }
    private int top() { return height - 122; }

    @Override protected void init() {
        hovered = -1;
        super.init();

        int x = left(), y = top();
        if (ready()) {
            for (int i = 0; i < buttons.length; i++) {
                int index = i, row = i / 2;
                int bx = x + (row % 2) * 150 + (i % 2) * 116;
                buttons[i] = addRenderableWidget(new RadialButton(bx, y + 18 + row / 2 * 20, 26,
                        Component.literal(i % 2 == 0 ? "−" : "+"), b -> {
                    draft = next(index);
                    refresh();
                }));
            }
            apply = addRenderableWidget(new RadialButton(x + 150, y + 94, 142, tr("apply"), b -> {
                if (current() && apply.active)
                    PacketDistributor.sendToServer(new CopyCoordsPayload(draft.start(), draft.end()));
                onClose();
            }));
            apply.selected = true;
            refresh();
        }
        addRenderableWidget(new RadialButton(x + (ready() ? 0 : 75), y + 94, 142,
                Component.translatable("gui.cancel"), b -> onClose()));
    }

    private CopyBounds next(int index) {
        return draft.move(original, face(index / 2), index % 2 == 0 ? -1 : 1);
    }

    private void refresh() {
        for (int i = 0; i < buttons.length; i++) {
            var n = next(i);
            buttons[i].active = n != draft && (n.fits() || i % 2 == 0)
                    && minecraft.level.isInWorldBounds(n.start()) && minecraft.level.isInWorldBounds(n.end())
                    && !n.start().equals(GadgetNBT.nullPos) && !n.end().equals(GadgetNBT.nullPos);
        }
        apply.active = draft.fits() && !original.equals(draft);
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
        int x = left(), y = top();
        g.fill(x - 6, y - 4, x + 298, y + 118, 0xff162736);
        if (!ready()) {
            g.drawCenteredString(font, title, width / 2, y + 27, 0xffffffff);
            g.drawCenteredString(font, tr("missing"), width / 2, y + 51, 0xffffce82);
            return;
        }
        var dir = CopyBounds.forward(minecraft.player.getYRot(), forward);
        if (dir != forward) {
            forward = dir;
            refresh();
        }
        hovered = -1;
        for (int i = 0; i < buttons.length; i++)
            if (!looking && buttons[i].isMouseOver(mx, my)) hovered = i;
        if (!looking && hovered < 0 && minecraft.getLastInputType().isKeyboard())
            for (int i = 0; i < buttons.length; i++) if (buttons[i].isFocused()) hovered = i;
        g.drawString(font, title, x, y + 3, 0xffffffff);
        String size = draft.size(face(0).getAxis()) + " × " + draft.size(forward.getAxis())
                + " × " + draft.size(Direction.Axis.Y) + "   ·   " + draft.volume();
        g.drawString(font, size, x + 292 - font.width(size), y + 3, draft.fits() ? 0xff98ffa7 : 0xffff9576);
        for (int i = 0; i < LABELS.length; i++) {
            int bx = x + i % 2 * 150, by = y + 18 + i / 2 * 20;
            boolean selected = hovered >= 0 && hovered / 2 == i;
            g.fill(bx + 27, by, bx + 115, by + 18, selected ? 0x5548bdae : 0x18ffffff);
            g.drawCenteredString(font, tr(LABELS[i]), bx + 71, by + 5, selected ? 0xff9affed : 0xffefefef);
        }
        String hint = !draft.fits() ? "limit" : hovered < 0 ? "hint" : !buttons[hovered].active
                ? (hovered % 2 == 0 ? "minimum" : "limit") : hovered % 2 == 0 ? "shrink" : "grow";
        g.drawCenteredString(font, tr(hint), width / 2, y + 81, 0xffdfdfdf);
    }

    public static boolean preview(com.mojang.blaze3d.vertex.PoseStack pose) {
        if (!(Minecraft.getInstance().screen instanceof BoundsScreen screen) || !screen.ready()) return false;
        int i = screen.hovered;
        BoundsPreview.draw(pose, screen.draft, i < 0 ? null : screen.face(i / 2),
                i < 0 || !screen.buttons[i].active ? 0 : i % 2 == 0 ? -1 : 1);
        return true;
    }
}
