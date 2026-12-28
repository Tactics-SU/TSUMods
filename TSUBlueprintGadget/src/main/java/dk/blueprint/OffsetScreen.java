package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.VectorHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Objects;

/** The preview uses a temporary hit point and offset. Only Apply writes to the held gadget. */
public final class OffsetScreen extends DirectionScreen {
    private static final String[] LABELS = {"left", "right", "forward", "back", "up", "down"};
    private static final String[] AXES = {"X", "Y", "Z"};
    private final ItemStack tool;
    private final BlockPos original, fixedHit;
    private final BlockPos base;
    private final AxisLocks saved;
    private final RadialButton[] toggles = new RadialButton[3];
    private final EditBox[] fields = new EditBox[3];
    private final String[] input = new String[3];
    private boolean syncing;
    private int mask;
    private boolean valid;
    private AxisLocks locks;
    private final float yaw, pitch;
    private final RadialButton[] moves = new RadialButton[6];
    private RadialButton apply, reset;
    BlockPos draft;

    OffsetScreen(ItemStack stack) {
        super(Component.translatable("bp.offset"));
        tool = stack.copy();
        original = draft = GadgetNBT.getRelativePaste(stack);
        saved = locks = AxisLocks.read(stack);
        mask = saved.mask();
        var player = Minecraft.getInstance().player;
        yaw = player.getYRot();
        pitch = player.getXRot();
        var hit = VectorHelper.getLookingAt(player, stack);
        fixedHit = GadgetNBT.getAnchorPos(stack).equals(GadgetNBT.nullPos) && hit.getType() == HitResult.Type.BLOCK
                ? hit.getBlockPos() : null;
        var target = anchorPoint(stack);
        base = target.equals(GadgetNBT.nullPos) ? player.blockPosition() : target.above();
        var point = saved.apply(base.offset(draft));
        for (var axis : Direction.Axis.values()) input[axis.ordinal()] = Integer.toString(point.get(axis));
    }

    private BlockPos anchorPoint(ItemStack stack) {
        return fixedHit != null ? fixedHit : GadgetNBT.getAnchorPos(stack);
    }

    public static BlockPos anchor(BlockPos anchor) {
        return Minecraft.getInstance().screen instanceof OffsetScreen s && s.fixedHit != null ? s.fixedHit : anchor;
    }

    public static BlockPos origin(ItemStack stack, BlockPos origin) {
        if (Minecraft.getInstance().screen instanceof OffsetScreen s)
            return s.locks.apply(origin.subtract(GadgetNBT.getRelativePaste(stack)).offset(s.draft));
        return AxisLocks.read(stack).apply(origin);
    }

    private boolean current() {
        if (minecraft.player == null) return false;
        var held = BaseGadget.getGadget(minecraft.player);
        var key = BG2DataComponents.GADGET_UUID;
        return held.is(tool.getItem()) && Objects.equals(held.get(key), tool.get(key)) && AxisLocks.supports(held)
                && original.equals(GadgetNBT.getRelativePaste(held)) && saved.equals(AxisLocks.read(held))
                && GadgetNBT.getAnchorPos(tool).equals(GadgetNBT.getAnchorPos(held));
    }

    @Override public void tick() {
        if (!current()) onClose();
    }

    @Override public void removed() {
        // With no permanent anchor, return the crosshair to the block used for this preview.
        if (fixedHit != null && minecraft.player != null) {
            minecraft.player.setYRot(yaw);
            minecraft.player.setXRot(pitch);
        }
        super.removed();
    }

    private static Component tr(String id, Object... args) {
        return Component.translatable("bp.offset." + id, args);
    }

    @Override protected void init() {
        super.init();
        int x = width / 2 - 146, y = height - 122;
        for (int i = 0; i < 3; i++) {
            int axis = i, bx = x + i * 99;
            toggles[i] = addRenderableWidget(new RadialButton(bx, y - 4, 29,
                    Component.literal("   " + AXES[i]), b -> {
                mask ^= 1 << axis;
                refresh();
            }));
            var box = fields[i] = addRenderableWidget(new EditBox(font, bx + 31, y - 3, 62, 16,
                    Component.literal(AXES[i])));
            box.setMaxLength(9);
            box.setFilter(v -> v.matches("-?[0-9]{0,8}"));
            box.setValue(input[i]);
            box.setResponder(v -> {
                if (syncing) return;
                input[axis] = v;
                mask |= 1 << axis;
                refresh();
            });
        }
        for (int i = 0; i < moves.length; i++) {
            int row = i;
            moves[i] = addRenderableWidget(new RadialButton(x + (i % 2) * 150, y + 18 + i / 2 * 20,
                    142, tr(LABELS[i]), b -> {
                var d = face(row);
                if (locked(d)) {
                    int axis = d.getAxis().ordinal();
                    input[axis] = Integer.toString(number(axis) + d.getAxisDirection().getStep());
                } else draft = draft.relative(d);
                refresh();
            }));
        }
        addRenderableWidget(new RadialButton(x, y + 94, 94, Component.translatable("gui.cancel"), b -> onClose()));
        reset = addRenderableWidget(new RadialButton(x + 99, y + 94, 94, tr("reset"), b -> {
            draft = cleared();
            refresh();
        }));
        apply = addRenderableWidget(new RadialButton(x + 198, y + 94, 94, Component.translatable("bp.bounds.apply"), b -> {
            if (current() && apply.active)
                PacketDistributor.sendToServer(new Blueprint.Request(locks.request(tool, draft)));
            onClose();
        }));
        apply.selected = true;
        refresh();
    }

    private boolean locked(Direction d) {
        return (mask & (1 << d.getAxis().ordinal())) != 0;
    }

    private BlockPos cleared() {
        return new BlockPos(locked(Direction.EAST) ? draft.getX() : 0, locked(Direction.UP) ? draft.getY() : 0,
                locked(Direction.SOUTH) ? draft.getZ() : 0);
    }

    private int number(int i) {
        return input[i].isEmpty() || input[i].equals("-") ? 0 : Integer.parseInt(input[i]);
    }

    private boolean inBounds(int i, int n) {
        return i == 1 ? !minecraft.level.isOutsideBuildHeight(n) : n >= -30000000 && n < 30000000;
    }

    private void refreshAxes() {
        var point = base.offset(draft);
        valid = true;
        syncing = true;
        for (int i = 0; i < 3; i++) {
            boolean fixed = (mask & (1 << i)) != 0;
            if (!fixed) input[i] = Integer.toString(point.get(Direction.Axis.values()[i]));
            boolean ok = !fixed || !input[i].isEmpty() && !input[i].equals("-") && inBounds(i, number(i));
            valid &= ok;
            toggles[i].selected = fixed;
            toggles[i].setTooltip(Tooltip.create(tr(fixed ? "release" : "fix", AXES[i])));
            if (!fields[i].getValue().equals(input[i])) fields[i].setValue(input[i]);
            fields[i].setTextColor(!ok ? 0xffff7979 : fixed ? 0xff9fe0ff : 0xffdddddd);
        }
        syncing = false;
        if (valid) locks = new AxisLocks(mask, new BlockPos((mask & 1) == 0 ? 0 : number(0),
                (mask & 2) == 0 ? 0 : number(1), (mask & 4) == 0 ? 0 : number(2)));
    }

    private void refresh() {
        refreshAxes();
        for (int i = 0; i < moves.length; i++) {
            var d = face(i);
            int value = draft.get(d.getAxis()) * d.getAxisDirection().getStep();
            var label = tr(LABELS[i]).copy();
            int axis = d.getAxis().ordinal();
            if (locked(d)) label.append("  ·  " + AXES[axis]);
            else if (value > 0) label.append("  ·  " + value);
            moves[i].setMessage(label);
            moves[i].active = valid && (locked(d) ? inBounds(axis, number(axis) + d.getAxisDirection().getStep())
                    : value < AxisLocks.OFFSET_LIMIT);
            moves[i].selected = !locked(d) && value > 0;
        }
        reset.active = !draft.equals(cleared());
        apply.active = valid && (!draft.equals(original) || !locks.equals(saved));
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
        var dir = CopyBounds.forward(minecraft.player.getYRot(), forward);
        if (forward != dir) {
            forward = dir;
            refresh();
        }
        int x = width / 2 - 146, y = height - 122;
        g.fill(x - 6, y - 24, x + 298, y + 118, 0xff162736);
        g.drawCenteredString(font, title, width / 2, y - 18, 0xffffffff);
        Component hint = Component.translatable(anchorPoint(tool).equals(GadgetNBT.nullPos)
                ? "bp.axesFeet" : "bp.bounds.hint");
        for (int i = 0; i < moves.length; i++) {
            var b = moves[i];
            if (looking || mx < b.getX() || mx >= b.getX() + b.getWidth()
                    || my < b.getY() || my >= b.getY() + b.getHeight()) continue;
            var d = face(i);
            hint = locked(d) ? b.active ? tr("moveLock", AXES[d.getAxis().ordinal()]) : Component.translatable("bp.axesInvalid")
                    : b.active ? tr("move", tr(LABELS[i])) : tr("limit", AxisLocks.OFFSET_LIMIT);
        }
        if (reset.isMouseOver(mx, my)) hint = tr("clearFree");
        if (!valid) hint = Component.translatable("bp.axesInvalid");
        g.drawCenteredString(font, hint, width / 2, y + 81, valid ? 0xffdfdfdf : 0xffff7979);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        super.render(g, mx, my, tick);
        for (var b : toggles) {
            int x = b.getX() + 5, y = b.getY() + 4;
            int color = b.selected ? 0xff9fe0ff : 0xffcccccc;
            g.renderOutline(x + (b.selected ? 1 : 4), y, 6, 6, color);
            g.fill(x, y + 4, x + 8, y + 10, color);
            g.fill(x + 3, y + 5, x + 5, y + 8, 0xff101923);
        }
    }
}
