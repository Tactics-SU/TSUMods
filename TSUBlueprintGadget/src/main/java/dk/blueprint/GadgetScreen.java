package dk.blueprint;

import com.direwolf20.buildinggadgets2.client.KeyBindings;
import com.direwolf20.buildinggadgets2.client.screen.MaterialListGUI;
import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.common.network.data.*;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.GadgetNBT.ToggleableSettings;
import com.direwolf20.buildinggadgets2.util.modes.BaseMode;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import static dk.blueprint.UiFrame.tr;

/** Только TSU. Меню обычных гаджетов остаётся за BG2. */
class GadgetScreen extends DirectionScreen {
    private static final int SIDE = 32;
    private static final int PITCH = SIDE + 4;
    private static final int GAP = 20;
    private final boolean mainHand;
    private boolean held;
    private GadgetMode mode;
    private ShapeWheel wheel;
    private UiFrame ui;
    private int cx, cy, radius, tabWidth, copyShape;
    private int hover = -1, clicked = -1, selected = -1;
    private boolean direct;
    private BaseMode currentShape;
    private RadialButton renderType;
    private final ItemStack[] icons;

    GadgetScreen(ItemStack stack) {
        super(Component.translatable("item.blueprint_gadget.blueprint_gadget"));
        mainHand = Minecraft.getInstance().player.getMainHandItem() == stack;
        held = down();
        icons = new ItemStack[GadgetMode.values().length];
        for (var target : GadgetMode.values()) {
            var icon = new ItemStack(stack.getItem());
            GadgetNBT.setMode(icon, target.selected(stack));
            icons[target.ordinal()] = icon;
        }
    }

    private boolean down() {
        var key = KeyBindings.menuSettings.getKey();
        long window = Minecraft.getInstance().getWindow().getWindow();
        return key.getType() == InputConstants.Type.MOUSE
                ? GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS
                : key.getValue() >= 0 && InputConstants.isKeyDown(window, key.getValue());
    }

    protected ItemStack tool() {
        return mainHand ? minecraft.player.getMainHandItem() : minecraft.player.getOffhandItem();
    }

    private void select(GadgetMode target, BaseMode shape, boolean library) {
        if (target == GadgetMode.TERRAIN) held = false;
        send(new Blueprint.Request(target.request(shape, library)));
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float tick) {}

    @Override protected void init() {
        super.init();
        ui = new UiFrame(font);
        mode = GadgetMode.of(tool());
        direct = GadgetCopy.direct(tool());
        currentShape = Construction.current(tool());
        cx = width / 2;
        cy = height / 2;
        radius = Math.min(87, (height - 102) / 2);
        tabWidth = Math.min(100, (width - 40) / icons.length);
        hover = clicked = selected = -1;
        copyShape = mode == GadgetMode.COPYING ? GadgetCopy.shape(tool(), false) : 0;
        addTabs();
        if (mode == GadgetMode.TERRAIN) return;
        addSideButtons();
        wheel = new ShapeWheel(cx, cy, radius, currentShape == null ? editingEntries() : buildingEntries());
        addFooter();
    }

    private void addTabs() {
        int w = tabWidth;
        int x = cx - icons.length * w / 2 - 11, y = tabsY();
        for (var target : GadgetMode.values()) {
            int i = target.ordinal();
            var tab = button(x + w * i, y, w - 2, target.label, () -> select(target, null, false));
            tab.item = icons[i];
            tab.selected = target == (direct ? GadgetMode.COPYING : mode);
            tab.hint = tr("g.mode" + i);
            if (font.width(tab.getMessage()) > w - 22) tab.item = null;
            if (font.width(tab.getMessage()) > w - 6) {
                tab.item = icons[i];
                tab.label = "";
                tab.hint = tr(target.label) + "\n" + tab.hint;
            }
        }
        var folder = button(x + icons.length * w, y, 22, "library", () -> {
            onClose();
            select(GadgetMode.BLUEPRINTS, null, true);
        });
        folder.symbol = PanelIcon.FOLDER;
        folder.label = "";
        folder.hint = tr("g.library");
    }

    private void addSideButtons() {
        int left = cx - radius - GAP - SIDE, right = cx + radius + GAP;
        int middle = cy - SIDE / 2;
        action(left, middle - PITCH, "anchor", "anchor", () -> send(new AnchorPayload())).lit =
                () -> !GadgetNBT.getAnchorPos(tool()).equals(GadgetNBT.nullPos);
        action(left, middle, "undo", "undo", () -> send(new UndoPayload()));
        setting(left, middle + PITCH, "fluid", "raytrace_fluid", ToggleableSettings.RAYTRACE_FLUID);
        if (currentShape != null) {
            boolean exchange = mode == GadgetMode.EXCHANGING;
            boolean surface = currentShape.getId().getPath().equals("surface");
            boolean me = MeSupply.available();
            int first = middle - (surface ? PITCH : 0) - (me ? PITCH / 2 : 0);
            if (exchange) setting(right, first, "tiles", "affecttiles", ToggleableSettings.AFFECT_TILES);
            else setting(right, first, "top", "building_place_atop", ToggleableSettings.PLACE_ON_TOP);
            if (surface) {
                setting(right, first + PITCH, "fuzzy", "fuzzy", ToggleableSettings.FUZZY);
                setting(right, first + 2 * PITCH, "connected", "connected_area", ToggleableSettings.CONNECTED_AREA);
            }
            if (me) {
                int y = first + (surface ? 3 : 1) * PITCH;
                var toggle = button(right, y, SIDE, "g.me", () -> ClientKeys.request("toggleModeMe"));
                toggle.setHeight(SIDE);
                toggle.toggle = true;
                toggle.caption = tr("side.me");
                toggle.hint = tr("autoMe") + "\n" + tr("autoMeHint");
                toggle.lit = () -> GadgetStorage.autoMe(tool());
            }
        } else {
            boolean copy = mode == GadgetMode.COPYING;
            if (!copy) {
                setting(right, middle - PITCH, "replace", "paste_replace", ToggleableSettings.PASTE_REPLACE);
                action(right, middle, "materials", "copypaste_materiallist",
                        () -> minecraft.setScreen(new MaterialListGUI(tool())));
            }
            var bind = action(right, copy ? middle : middle + PITCH, "bind", null, () -> toggle(ToggleableSettings.BIND));
            bind.symbol = PanelIcon.TERMINAL;
            bind.lit = () -> enabled(ToggleableSettings.BIND);
        }
    }

    private List<ShapeWheel.Entry> buildingEntries() {
        var shapes = Construction.shapes(mode == GadgetMode.EXCHANGING);
        selected = shapes.indexOf(currentShape);
        var entries = new ArrayList<ShapeWheel.Entry>();
        for (var shape : shapes) {
            String name = Component.translatable(shape.i18n()).getString();
            entries.add(new ShapeWheel.Entry(name, name + "\n" + tr("g.tip." + shape.getId().getPath()),
                    shape.icon(), null, () -> select(mode, shape, false)));
        }
        return entries;
    }

    private List<ShapeWheel.Entry> editingEntries() {
        boolean copy = mode == GadgetMode.COPYING;
        var pencil = new ShapeWheel.Entry(tr("g.pencil"), tr(copy ? "bounds" : "offset"),
                icon("copypaste_opengui"), null,
                () -> minecraft.setScreen(copy ? new BoundsScreen(tool()) : new OffsetScreen(tool())));
        if (copy) {
            selected = 2 - Integer.signum(copyShape);
            return List.of(pencil, area("down", PanelIcon.DOWN, 1),
                    area("rect", PanelIcon.RECTANGLE, 0), area("up", PanelIcon.UPHILL, -1));
        }
        return List.of(pencil,
                new ShapeWheel.Entry("90°", tr("rotateRight"), icon("rotate"), null, () -> send(new RotatePayload())),
                new ShapeWheel.Entry("Z", tr("mirrorZ"), null, PanelIcon.MIRROR_Z, () -> ClientKeys.request("mirrorZ")),
                new ShapeWheel.Entry("X", tr("mirrorX"), null, PanelIcon.MIRROR_X, () -> ClientKeys.request("mirrorX")));
    }

    private int footerY() {
        return cy + radius + 6;
    }

    private void addFooter() {
        if (currentShape != null || copyShape != 0) {
            int start = currentShape == null ? cx - 57 : cx - 111;
            button(start, footerY() + 3, 20, "g.less", () -> range(-2)).label = "−";
            button(start + 94, footerY() + 3, 20, "g.more", () -> range(2)).label = "+";
        }
        boolean copy = mode == GadgetMode.COPYING;
        if (copy || direct) {
            var paste = button(cx - 10, footerY() + 26, 124, direct ? "g.copyAgain" : "g.paste", () -> {
                var request = new CompoundTag();
                request.putString("op", GadgetMode.OP);
                request.putString("mode", direct ? GadgetCopy.COPY : GadgetCopy.PASTE);
                send(new Blueprint.Request(request));
                onClose();
            });
            paste.primary = true;
            paste.hint = tr(direct ? "g.copyHint" : "g.pasteHint");
        }
        renderType = button(cx - (copy || direct ? 114 : 60), footerY() + 26, copy || direct ? 100 : 120, "g.render", () ->
                send(new RenderChangePayload(GadgetNBT.getRenderType(tool()).next().getPosition())));
    }

    private ShapeWheel.Entry area(String key, PanelIcon symbol, int sign) {
        String name = tr("g." + key);
        return new ShapeWheel.Entry(name, name + "\n" + tr("shapeHint"), null, symbol,
                () -> setArea(sign * (copyShape == 0 ? 5 : Math.abs(copyShape))));
    }

    private void setArea(int width) {
        var tag = new CompoundTag();
        tag.putString("op", "copyShape");
        tag.putInt("shape", width);
        PacketDistributor.sendToServer(new Blueprint.Request(tag));
    }

    private void range(int delta) {
        if (mode == GadgetMode.COPYING)
            setArea(Integer.signum(copyShape) * Math.clamp(Math.abs(copyShape) + delta, 1, 511));
        else send(new RangeChangePayload(Math.clamp(GadgetNBT.getToolRange(tool()) + delta, 1, 15)));
    }

    private boolean enabled(ToggleableSettings setting) {
        return GadgetNBT.getSetting(tool(), setting.getName());
    }

    private void toggle(ToggleableSettings setting) {
        send(new ToggleSettingPayload(setting.getName()));
    }

    private void send(net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        PacketDistributor.sendToServer(payload);
    }

    private RadialButton button(int x, int y, int w, String key, Runnable action) {
        var b = new RadialButton(x, y, w, Component.translatable("bp." + key), ignored -> action.run());
        b.menuWidth = width;
        b.hint = tr(key);
        return addRenderableWidget(b);
    }

    private ResourceLocation icon(String path) {
        return ResourceLocation.fromNamespaceAndPath("buildinggadgets2", "textures/gui/setting/" + path + ".png");
    }

    private RadialButton action(int x, int y, String key, String texture, Runnable click) {
        var b = button(x, y, SIDE, "g." + key, click);
        b.setHeight(SIDE);
        b.label = "";
        b.toggle = !key.equals("undo") && !key.equals("materials");
        b.caption = tr("side." + key);
        if (texture != null) b.texture = icon(texture);
        b.hint = tr("g." + key) + "\n" + tr("g.tip." + key);
        return b;
    }

    private void setting(int x, int y, String key, String path, ToggleableSettings setting) {
        action(x, y, key, path, () -> toggle(setting)).lit = () -> enabled(setting);
    }

    @Override public void tick() {
        if (minecraft.player == null || !(tool().getItem() instanceof Blueprint.Gadget)
                || BaseGadget.getGadget(minecraft.player) != tool()) {
            onClose();
            return;
        }
        if (GadgetMode.TERRAIN.matches(tool()) != (this instanceof TerrainScreen)) {
            minecraft.setScreen(open(tool()));
            return;
        }
        if (this instanceof TerrainScreen) return;
        if (held && !down()) {
            if (hover != clicked && hover >= 0 && mode == GadgetMode.of(tool()))
                wheel.shapes.get(hover).action().run();
            if (minecraft.screen == this) onClose();
            return;
        }
        if (mode != GadgetMode.of(tool()) || direct != GadgetCopy.direct(tool()) || currentShape != Construction.current(tool())
                || mode == GadgetMode.COPYING && copyShape != GadgetCopy.shape(tool(), false)) rebuildWidgets();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 1 && !(this instanceof TerrainScreen)) return false;
        if (button == 0 && wheel != null) {
            int index = wheel.hit(x, y);
            clicked = index;
            if (index >= 0) {
                wheel.shapes.get(index).action().run();
                if (currentShape != null) onClose();
                else hover = -1;
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    static GadgetScreen open(ItemStack tool) {
        return GadgetMode.TERRAIN.matches(tool) ? new TerrainScreen(tool) : new GadgetScreen(tool);
    }

    private int tabsY() { return mode == GadgetMode.TERRAIN ? 9 : cy - radius - 32; }

    protected void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xff162736);
        g.renderOutline(x, y, w, h, 0xff648397);
    }

    @Override public void render(GuiGraphics g, int x, int y, float tick) {
        if (!(tool().getItem() instanceof Blueprint.Gadget)) return;
        ui.begin(x, y, true);
        if (mode != GadgetMode.TERRAIN) g.fill(0, 0, width, height, 0x58081323);
        panel(g, cx - icons.length * tabWidth / 2 - 14, tabsY() - 3, tabWidth * icons.length + 28, 24);
        if (wheel != null) {
            drawWheel(g, x, y);
            drawFooter(g, x, y);
        }
        super.render(g, x, y, tick);
        drawHint(g, x, y);
    }

    private void drawWheel(GuiGraphics g, int x, int y) {
        hover = wheel.hit(x, y);
        if (clicked != hover) clicked = -1;
        wheel.draw(g, selected, hover);
        int index = hover < 0 ? selected : hover;
        String name = index < 0 ? tr(direct ? "g.paste" : "blueprintMode") : wheel.shapes.get(index).name();
        if (hover >= 0) ui.tip = wheel.shapes.get(hover).hint();
        g.renderItem(icons[(direct ? GadgetMode.COPYING : mode).ordinal()], cx - 8, cy - 15);
        float scale = Math.min(1f, radius * .75f / Math.max(1, font.width(name)));
        g.pose().pushPose();
        g.pose().translate(cx, cy + 3, 0);
        g.pose().scale(scale, scale, 1);
        g.drawCenteredString(font, name, 0, 0, 0xff9fe0ff);
        g.pose().popPose();
    }

    private void drawFooter(GuiGraphics g, int x, int y) {
        int y0 = footerY() + 3;
        int halfWidth = copyShape != 0 ? 60 : 114;
        panel(g, cx - halfWidth, footerY(), halfWidth * 2, 24);
        if (currentShape != null) {
            g.drawCenteredString(font, tr("g.range") + " " + GadgetNBT.getToolRange(tool()), cx - 54, y0 + 5, 0xff9fe0ff);
            var block = GadgetNBT.getGadgetBlockState(tool());
            String sample = block.isAir() ? tr("g.sample") : block.getBlock().getName().getString();
            if (!block.isAir()) g.renderItem(new ItemStack(block.getBlock()), cx + 7, y0 + 1);
            g.drawString(font, ui.fit(sample, 85), cx + 25, y0 + 5, 0xffeef6fa);
            if (x >= cx + 5 && x <= cx + 111 && y >= y0 && y <= y0 + 18) ui.tip = sample + "\n" + tr("g.sample");
        } else if (copyShape != 0) {
            g.drawCenteredString(font, tr("g.width") + " " + Math.abs(copyShape), cx, y0 + 5, 0xff9fe0ff);
        } else {
            String title = mode == GadgetMode.COPYING ? tr("rectangle") : direct ? tr("lastCopy") : GadgetNBT.getTemplateName(tool());
            g.drawCenteredString(font, ui.fit(title.isBlank() ? tr("g.library") : title, 218),
                    cx, y0 + 5, 0xff9fe0ff);
        }
        String animation = Component.translatable(GadgetNBT.getRenderType(tool()).getLang()).getString();
        String full = tr("g.animation") + " · " + animation;
        renderType.label = font.width(full) <= renderType.getWidth() - 6 ? full : "↻ " + animation;
        renderType.hint = full + "\n" + tr("g.render");
    }

    private void drawHint(GuiGraphics g, int x, int y) {
        for (var child : children())
            if (child instanceof RadialButton b && b.isMouseOver(x, y) && b.hint != null)
                ui.tip = b.hint + (b.toggle ? "\n" + tr(b.lit.getAsBoolean() ? "enabledNow" : "disabledNow") : "");
        if (ui.showTip()) {
            var hintLines = font.split(Component.literal(ui.tip), Math.min(175, width - 18));
            g.renderTooltip(font, hintLines, x, y);
        }
    }
}
