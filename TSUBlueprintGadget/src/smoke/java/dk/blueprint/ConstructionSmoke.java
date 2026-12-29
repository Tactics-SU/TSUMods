package dk.blueprint;

import com.direwolf20.buildinggadgets2.client.screen.ModeRadialMenu;
import com.direwolf20.buildinggadgets2.common.network.data.ModeSwitchPayload;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.modes.Paste;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.network.PacketDistributor;

/** Тестовый клиент не держит G. Останавливаем автозакрытие и дожидаемся ответа сервера. */
final class ConstructionSmoke {
    private static java.util.UUID beforeMirror;
    private static int axisStep, axisRetries;
    private static boolean beforeMe;
    private static int menuScaleStep;

    private static void clickMe(Minecraft mc, boolean enabled) {
        var button = mc.screen.children().stream().filter(w -> w instanceof RadialButton b
                && b.getMessage().getString().equals(UiFrame.tr("g.me")))
                .map(w -> (RadialButton) w).findFirst().orElseThrow();
        if (button.lit.getAsBoolean() != enabled || !mc.screen.mouseClicked(button.getX()+42, button.getY()+16, 0))
            throw new AssertionError("ME switch");
    }
    static void openMenu(Minecraft mc, net.minecraft.world.item.ItemStack tool) {
        var menu = new ModeRadialMenu(tool) {
            @Override public void tick() {}
        };
        mc.setScreen(menu);
        if (mc.screen instanceof GadgetScreen screen) {
            GadgetScreen compact;
            for (int w : new int[]{320, 469, 470}) {
                compact = new GadgetScreen(tool);
                compact.init(mc, w, 240);
                checkSides(compact);
            }
            checkSides(screen);
            return;
        }
        try {
            var timer = ModeRadialMenu.class.getDeclaredField("timeIn");
            timer.setAccessible(true);
            timer.setInt(menu, 20);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void checkWheel(int radius, int count) {
        var wheel = WheelGeometry.get(radius, count);
        if (wheel != WheelGeometry.get(radius, count)) throw new AssertionError("wheel not reused");
        for (int i = 0; i < count; i++) {
            var icon = wheel.icons.get(i);
            if (wheel.sector(icon.x(), icon.y()) != i) throw new AssertionError("wrong sector for icon");
        }
        int size = 2 * radius + 1;
        boolean[][] drawn = new boolean[size][size];
        for (var run : wheel.runs) {
            int y = run.y();
            for (int x = run.x(); x < run.end(); x++) {
                int sector = wheel.sector(x, y);
                boolean edge = wheel.sector(x - 1, y) != sector || wheel.sector(x + 1, y) != sector
                        || wheel.sector(x, y - 1) != sector || wheel.sector(x, y + 1) != sector;
                if (drawn[y + radius][x + radius] || sector != run.sector() || edge != run.border())
                    throw new AssertionError("wheel overlap or wrong border");
                drawn[y + radius][x + radius] = true;
            }
        }
        for (int y = -radius; y <= radius; y++)
            for (int x = -radius; x <= radius; x++)
                if (drawn[y + radius][x + radius] != (wheel.sector(x, y) >= 0))
                    throw new AssertionError("wheel hit area differs from drawing");
    }

    private static void checkSides(GadgetScreen screen) {
        var animation = screen.children().stream().filter(w -> w instanceof RadialButton b
                && b.getMessage().getString().equals(UiFrame.tr("g.render")))
                .map(w -> (RadialButton) w).findFirst().orElseThrow();
        int bottom = screen.height / 2 + Math.min(87, (screen.height - 102) / 2) + 30;
        if (animation.getY() - bottom != 2 || animation.getY() + animation.getHeight() > screen.height)
            throw new AssertionError("animation button margin");
        for (boolean right : new boolean[]{false, true}) {
            var column = screen.children().stream().filter(w -> w instanceof RadialButton)
                    .map(w -> (RadialButton) w)
                    .filter(b -> b.getWidth() == 32 && (b.getX() > screen.width / 2) == right)
                    .sorted(java.util.Comparator.comparingInt(RadialButton::getY)).toList();
            boolean me = right && MeSupply.available()
                    && Construction.current(Minecraft.getInstance().player.getMainHandItem()) != null;
            int count = column.size() - (me ? 1 : 0);
            if (count != 3 && !(right && count == 1)) throw new AssertionError("side count");
            int y = screen.height / 2 - 16 - 18 * (column.size() - 1);
            for (var b : column) {
                if (b.getHeight() != 32 || b.getY() != y || b.getX() < 0 || b.getX() + 32 > screen.width
                        || !b.isMouseOver(b.getX() + 31, y + 31)) throw new AssertionError("side bounds");
                if ((screen.width >= 470) != b.isMouseOver(b.getX() + (right ? 42 : -10), y + 16))
                    throw new AssertionError("side caption");
                y += 36;
            }
        }
    }

    static void run(Minecraft mc) {
        // The game can receive hotbar scroll events between automated screens.
        if (ClientSmoke.stage <= 22 || ClientSmoke.stage == 30 || ClientSmoke.stage == 31) {
            if (!(mc.player.getMainHandItem().getItem() instanceof Blueprint.Gadget)) {
                for (int i = 0; i < 9; i++) {
                    if (mc.player.getInventory().getItem(i).getItem() instanceof Blueprint.Gadget) {
                        mc.player.getInventory().selected = i;
                        mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(i));
                        break;
                    }
                }
            }
        }
        var tool = mc.player.getMainHandItem();
        if (ClientSmoke.stage == 17 && axisStep < 5) {
            switch (axisStep++) {
                case 0 -> {
                    BoundsSmoke.clickOpenPencil(mc);
                }
                case 1 -> {
                    if (!(mc.screen instanceof OffsetScreen)) throw new AssertionError("XYZ menu");
                    mc.screen.mouseClicked(mc.screen.width / 2 - 33, mc.screen.height - 117, 0);
                }
                case 2 -> {
                    Screenshot.grab(mc.gameDirectory, "review-axes.png", mc.getMainRenderTarget(), System.out::println);
                    mc.screen.mouseClicked(mc.screen.width / 2 + 100, mc.screen.height - 19, 0);
                }
                case 3 -> {
                    if (AxisLocks.read(tool).mask() != 2) {
                        if (++axisRetries > 5) throw new AssertionError("Y lock sync");
                        axisStep--;
                        return;
                    }
                    Screenshot.grab(mc.gameDirectory, "review-axes-hud.png", mc.getMainRenderTarget(), System.out::println);
                    System.out.println("Blueprint XYZ PASSED");
                    ClientSmoke.stage = 16;
                    axisStep++;
                }
            }
            return;
        }
        switch (ClientSmoke.stage++) {
            case 16, 20 -> {
                if (ClientSmoke.stage == 17) {
                    if (axisStep == 0) {
                        for (int radius : new int[]{69, 87})
                            for (int count : new int[]{4, 8}) checkWheel(radius, count);
                        System.out.println("Blueprint wheel geometry PASSED");
                    }
                    if (FillMarker.model(true) == mc.getModelManager().getMissingModel()
                            || FillMarker.model(false) == mc.getModelManager().getMissingModel())
                        throw new AssertionError("Missing placeholder model");
                    Screenshot.grab(mc.gameDirectory, "review-fill-ghost.png", mc.getMainRenderTarget(), System.out::println);
                    System.out.println("Blueprint fill marker model PASSED");
                }
                if (ClientSmoke.stage == 21 && Construction.current(tool) == null)
                    throw new AssertionError("Server did not enter building mode");
                openMenu(mc, tool);
            }
            case 18 -> {
                if (beforeMirror.equals(GadgetNBT.getCopyUUID(tool)))
                    throw new AssertionError("Radial mirror did not refresh the working copy");
                System.out.println("Blueprint radial mirror PASSED");
                mc.player.setXRot(32);
                var server = mc.getSingleplayerServer();
                var id = mc.player.getUUID();
                server.execute(() -> {
                    var held = server.getPlayerList().getPlayer(id).getMainHandItem();
                    GadgetNBT.setToolRange(held, 3);
                    GadgetNBT.setGadgetBlockState(held,
                            net.minecraft.world.level.block.Blocks.GOLD_BLOCK.defaultBlockState());
                });
            }
            case 19 -> {
                if (GadgetNBT.getToolRange(tool) != 3 || GadgetNBT.getGadgetBlockState(tool).isAir())
                    throw new AssertionError("Missing selected block or range");
                Screenshot.grab(mc.gameDirectory, "building-preview.png", mc.getMainRenderTarget(), System.out::println);
            }
            case 17, 21 -> {
                boolean entering = ClientSmoke.stage == 18;
                if (!entering && menuScaleStep < 3) {
                    int scale = 2 + menuScaleStep++;
                    checkSides((GadgetScreen) mc.screen);
                    Screenshot.grab(mc.gameDirectory, "review-menu-" + scale + ".png", mc.getMainRenderTarget(), System.out::println);
                    mc.options.guiScale().set(scale == 4 ? 2 : scale + 1);
                    mc.resizeDisplay();
                    ClientSmoke.stage = 21;
                    return;
                }
                Screenshot.grab(mc.gameDirectory, entering ? "building-main.png" : "building-shapes.png",
                        mc.getMainRenderTarget(), System.out::println);
                if (entering) {
                    beforeMirror = GadgetNBT.getCopyUUID(tool);
                    if (!(mc.screen instanceof GadgetScreen menu)
                            || !menu.mouseClicked(menu.width / 2 - 54, menu.height / 2, 0))
                        throw new AssertionError("Cannot click radial mirror");
                }
                if (!entering && MeSupply.available()) {
                    beforeMe = GadgetStorage.autoMe(tool);
                    clickMe(mc, beforeMe);
                }
                String tab = UiFrame.tr(entering ? "buildingMode" : "g.exchange");
                var button = mc.screen.children().stream().filter(w -> w instanceof RadialButton b
                        && b.getMessage().getString().equals(tab)).map(w -> (RadialButton) w).findFirst().orElseThrow();
                mc.screen.mouseClicked(button.getX() + 5, button.getY() + 5, 0);
                if (entering) mc.setScreen(null);
                else ClientSmoke.stage = 30;
            }
            case 30 -> {
                if (!GadgetMode.EXCHANGING.matches(tool) || !GadgetNBT.getMode(tool).isExchanging)
                    throw new AssertionError("exchange mode");
                if (!(mc.screen instanceof GadgetScreen)) throw new AssertionError("menu closed on tab change");
                mc.setScreen(null);
                ClientSmoke.stage = 37;
            }
            case 37 -> {
                Screenshot.grab(mc.gameDirectory, "exchange-hand.png", mc.getMainRenderTarget(), System.out::println);
                openMenu(mc, tool);
                ClientSmoke.stage = 31;
            }
            case 31 -> {
                checkSides((GadgetScreen) mc.screen);
                Screenshot.grab(mc.gameDirectory, "exchange-wheel.png", mc.getMainRenderTarget(), System.out::println);
                if (MeSupply.available()) {
                    if (GadgetStorage.autoMe(tool) == beforeMe) throw new AssertionError("building ME toggle");
                    clickMe(mc, !beforeMe);
                }
                var folder = mc.screen.children().stream().filter(w -> w instanceof RadialButton b
                        && b.symbol == PanelIcon.FOLDER).map(w -> (RadialButton) w).findFirst().orElseThrow();
                mc.screen.mouseClicked(folder.getX()+5, folder.getY()+5, 0);
            }
            case 32 -> {
                if (MeSupply.available() && GadgetStorage.autoMe(tool) != beforeMe)
                    throw new AssertionError("exchange ME toggle");
                if (!(mc.screen instanceof LibraryScreen)) throw new AssertionError("library from exchange");
                mc.screen.onClose();
                System.out.println("Blueprint exchange and library PASSED");
                ClientSmoke.stage = 22;
            }
            case 22 -> {
                if (!(GadgetNBT.getMode(tool) instanceof Paste) || !Library.active(tool))
                    throw new AssertionError("Failed to return to the active blueprint");
                System.out.println("Blueprint construction PASSED");
                PacketDistributor.sendToServer(new ModeSwitchPayload(false,
                        new com.direwolf20.buildinggadgets2.util.modes.Copy().getId()));
            }
            case 23 -> {
                if (!GadgetMode.COPYING.matches(tool)) throw new AssertionError("copy mode");
                Screenshot.grab(mc.gameDirectory, "copy-hand.png", mc.getMainRenderTarget(), System.out::println);
                openMenu(mc, tool);
                var server = mc.getSingleplayerServer();
                var id = mc.player.getUUID();
                server.execute(() -> {
                    var held = server.getPlayerList().getPlayer(id).getMainHandItem();
                    var cells = new java.util.ArrayList<com.direwolf20.buildinggadgets2.util.datatypes.StatePos>();
                    cells.add(new com.direwolf20.buildinggadgets2.util.datatypes.StatePos(
                            net.minecraft.world.level.block.Blocks.GOLD_BLOCK.defaultBlockState(), net.minecraft.core.BlockPos.ZERO));
                    com.direwolf20.buildinggadgets2.common.worlddata.BG2Data.get(server.overworld())
                            .addToCopyPaste(GadgetNBT.getUUID(GadgetCopy.buffer(held)), cells);
                });
                ClientSmoke.stage = 34;
            }
            case 34 -> {
                Screenshot.grab(mc.gameDirectory, "copy-rectangle.png", mc.getMainRenderTarget(), System.out::println);
                var paste = mc.screen.children().stream().filter(w -> w instanceof RadialButton b
                        && b.getMessage().getString().equals(UiFrame.tr("g.paste")))
                        .map(w -> (RadialButton) w).findFirst().orElseThrow();
                if (!mc.screen.mouseClicked(paste.getX()+5, paste.getY()+5, 0)) throw new AssertionError("paste click");
            }
            case 35 -> {
                if (!GadgetCopy.direct(tool) || !(GadgetNBT.getMode(tool) instanceof Paste))
                    throw new AssertionError("paste sync");
                Screenshot.grab(mc.gameDirectory, "direct-paste.png", mc.getMainRenderTarget(), System.out::println);
                openMenu(mc, tool);
                if (mc.screen.children().stream().noneMatch(w -> w instanceof RadialButton b && b.selected
                        && b.getMessage().getString().equals(UiFrame.tr("g.copy"))))
                    throw new AssertionError("paste tab");
                var copy = mc.screen.children().stream().filter(w -> w instanceof RadialButton b
                        && b.getMessage().getString().equals(UiFrame.tr("g.copyAgain")))
                        .map(w -> (RadialButton) w).findFirst().orElseThrow();
                if (!mc.screen.mouseClicked(copy.getX()+5, copy.getY()+5, 0)) throw new AssertionError("copy click");
            }
            case 36 -> {
                if (GadgetCopy.direct(tool) || !GadgetMode.COPYING.matches(tool) || !Library.active(tool))
                    throw new AssertionError("return to copy");
                System.out.println("Blueprint direct paste PASSED");
                openMenu(mc, tool);
                var menu = mc.screen;
                if (!(menu instanceof GadgetScreen) || !menu.mouseClicked(menu.width / 2 + 54, menu.height / 2, 0))
                    throw new AssertionError("copy area controls");
                ClientSmoke.stage = 33;
            }
            case 33 -> {
                if (GadgetCopy.shape(tool, false) <= 0) throw new AssertionError("diagonal");
                Screenshot.grab(mc.gameDirectory, "copy-wheel.png", mc.getMainRenderTarget(), System.out::println);
                BoundsSmoke.clickOpenPencil(mc);
                if (!(mc.screen instanceof BoundsScreen)) throw new AssertionError("bounds pencil");
                System.out.println("Blueprint area controls PASSED");
                mc.setScreen(null);
                var server = mc.getSingleplayerServer();
                var id = mc.player.getUUID();
                server.execute(() -> {
                    var player = server.getPlayerList().getPlayer(id);
                    var standard = new net.minecraft.world.item.ItemStack(
                            com.direwolf20.buildinggadgets2.setup.Registration.CopyPaste_Gadget.get());
                    GadgetNBT.setMode(standard, new Paste());
                    GadgetNBT.getUUID(standard);
                    player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, standard);
                    player.containerMenu.broadcastChanges();
                });
                ClientSmoke.stage = 25;
            }
            case 25 -> {
                if (!tool.is(com.direwolf20.buildinggadgets2.setup.Registration.CopyPaste_Gadget.get())
                        || AxisLocks.read(tool).mask() != 0) throw new AssertionError("independent gadget");
                openMenu(mc, tool);
            }
            case 26 -> {
                Screenshot.grab(mc.gameDirectory, "review-copy-menu.png", mc.getMainRenderTarget(), System.out::println);
                BoundsSmoke.clickOpenPencil(mc);
            }
            case 27 -> {
                if (!(mc.screen instanceof OffsetScreen)) throw new AssertionError("ordinary XYZ menu");
                int x = mc.screen.width / 2, y = mc.screen.height - 117;
                mc.screen.mouseClicked(x - 132, y, 0);
                mc.screen.mouseClicked(x - 33, y, 0);
            }
            case 28 -> {
                Screenshot.grab(mc.gameDirectory, "review-copy-axes.png", mc.getMainRenderTarget(), System.out::println);
                mc.screen.mouseClicked(mc.screen.width / 2 + 100, mc.screen.height - 19, 0);
            }
            case 29 -> {
                if (AxisLocks.read(tool).mask() != 3) throw new AssertionError("ordinary XY lock sync");
                System.out.println("Blueprint ordinary XYZ PASSED");
                ClientSmoke.stage = 24;
            }
        }
    }
}
