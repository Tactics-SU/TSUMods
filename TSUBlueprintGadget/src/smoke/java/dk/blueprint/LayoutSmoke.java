package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;

/** Отдельный плоский мир. Снимаем один чертёж без повторной загрузки между масштабами. */
final class LayoutSmoke {
    private static final boolean STATION = Boolean.getBoolean("blueprint.station");

    private static ArrayList<StatePos> stationCells() {
        var cells = new ArrayList<StatePos>();
        for (var point : BlockPos.betweenClosed(0, 0, 0, 78, 6, 161)) {
            int y = point.getY();
            var block = y < 3 ? Blocks.DIRT : Blocks.AIR;
            if (y == 3 && point.getZ() < 137) {
                block = point.getX() % 16 == 3 ? Blocks.STONE : Blocks.GRASS_BLOCK;
            }
            if (y == 4 && point.getZ() < 137 && point.getX() % 3 == 0) {
                block = Blocks.STONE_SLAB;
            }
            cells.add(new StatePos(block.defaultBlockState(), point.immutable()));
        }
        return cells;
    }
    private static boolean openingFolder;
    private static int layerZoom, contourStep;
    private static int areaStep, folderStep, guardStep;
    private static volatile String folderText;
    static void run(Minecraft mc) {
        if (ClientSmoke.stage == 1 && mc.screen == null) {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            ClientSmoke.stage++;
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(id);
                var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                        ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
                player.setItemInHand(InteractionHand.MAIN_HAND, tool);
                if (!GadgetNBT.getPasteReplace(tool))
                    GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
                if (Boolean.getBoolean("blueprint.me")) MeSmoke.addTerminal(player);
                player.getInventory().setItem(2, new ItemStack(Blocks.GLASS, 32));
                var catalog = Catalog.get(server, GadgetNBT.getUUID(tool));
                var row = catalog.create("", "Башня мага", false);
                var cells = new ArrayList<StatePos>();
                for (var point : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(6, 12, 6))) {
                    int x = point.getX(), y = point.getY(), z = point.getZ();
                    boolean a = x == 0 || x == 6, b = z == 0 || z == 6;
                    var block = Blocks.AIR;
                    if (y == 12) {
                        if ((a || b) && (x + z) % 2 == 0) block = Blocks.STONE_BRICK_WALL;
                    } else if (a && b) block = Blocks.SPRUCE_LOG;
                    else if (a || b) {
                        block = y % 4 == 0 ? Blocks.SPRUCE_PLANKS : Blocks.STONE_BRICKS;
                        if (y % 4 == 2 && (x == 3 || z == 3)) block = Blocks.GLASS;
                    } else if (y == 10) block = Blocks.OAK_PLANKS;
                    if (y == 0 && z == 2 && x == 2) block = Blocks.GRASS_BLOCK;
                    if (y == 0 && z == 2 && x == 3) block = Blocks.DIRT;
                    if (y == 0 && z == 2 && x == 4) block = Blocks.SAND;
                    if (y == 0 && z == 3 && x == 2) block = Blocks.SHORT_GRASS;
                    if (y == 0 && z == 3 && x == 4) block = Blocks.WATER;
                    cells.add(new StatePos(block.defaultBlockState(), point.immutable()));
                }
                try {
                    var model = BG2Data.statePosListToNBTMapArray(cells);
                    var marked = new java.util.BitSet();
                    for (int y : new int[]{0, 1, 2, 12}) marked.set(y * 49 + 3 * 7 + 3);
                    marked.set(12 * 49 + 48);
                    marked.set(0);
                    var occupied = new java.util.BitSet();
                    occupied.set(0);
                    new FillPlan(marked, Blocks.GLASS, occupied, Blocks.DIRT).write(model);
                    if (STATION) {
                        model = BG2Data.statePosListToNBTMapArray(stationCells());
                        row.putString("name", "Вокзал");
                    }
                    catalog.store(row, model);
                    catalog.rows.put(row.getString("id"), row);
                    new GadgetStorage(tool, BG2Data.get(server.overworld())).activate(row, AreaMask.working(model));
                    for (String name : java.util.List.of("Железная дорога", "Постройки", "Фермы")) {
                        var folder = catalog.create("", name, true);
                        catalog.rows.put(folder.getString("id"), folder);
                        if (name.equals("Железная дорога")) {
                            var child = catalog.create(folder.getString("id"), "Станция", true);
                            catalog.rows.put(child.getString("id"), child);
                            for (String part : java.util.List.of("Башня", "Вторая башня")) {
                                var copy = catalog.create(child.getString("id"), part, false);
                                catalog.store(copy, model);
                                catalog.rows.put(copy.getString("id"), copy);
                            }
                            folderText = FolderCode.encode(catalog, folder, player.level(), new net.minecraft.nbt.CompoundTag());
                        }
                    }
                    var second = catalog.create("", "Переход между башнями у станции", false);
                    catalog.store(second, BG2Data.statePosListToNBTMapArray(cells));
                    second.putBoolean("star", true);
                    catalog.rows.put(second.getString("id"), second);
                    catalog.setDirty();
                } catch (java.io.IOException error) {
                    throw new java.io.UncheckedIOException(error);
                }
                Library.open(player, tool, 2);
            });
            return;
        }
        if (ClientSmoke.stage >= 16) {
            ConstructionSmoke.run(mc);
            return;
        }
        if (!(mc.screen instanceof LibraryScreen screen)) return;
        int left = screen.width / 20;
        // Ждём исчезновения подсказки Minecraft о новых рецептах.
        if (ClientSmoke.stage == 2 && ClientSmoke.ticks < 260) return;
        switch (ClientSmoke.stage++) {
            case 2 -> {
                if (STATION) {
                    shot(mc, "station");
                    ClientSmoke.stage = 24;
                    return;
                }
                if (Boolean.getBoolean("blueprint.me"))
                    click(screen, screen.width - left - 45, screen.height - screen.height / 20 - 11);
            }
            case 3 -> {
                if (Boolean.getBoolean("blueprint.me")) {
                    if (!GadgetStorage.autoMe(mc.player.getMainHandItem()))
                        throw new AssertionError("Auto-fetch toggle not synced");
                    System.out.println("Blueprint auto ME toggle PASSED");
                }
                shot(mc, "library-2");
                click(screen, left + (int) Math.round((screen.width - 2 * left) * .235) - 20, screen.height / 20 + 12);
            }
            case 4 -> {
                if (areaStep < 10) {
                    if (areaStep == 0) click(screen, left + 16, screen.height - screen.height / 20 - 34);
                    else if (areaStep == 1) click(screen, screen.width / 2 - 157, 56);
                    else if (areaStep == 2) {
                        click(screen, screen.width / 2 + 23, 13);
                        screen.mouseClicked(screen.width / 2 - 52, screen.height / 2 + 17, 1);
                        screen.mouseReleased(screen.width / 2 - 52, screen.height / 2 + 17, 1);
                    }
                    else if (areaStep == 3) {
                        click(screen, screen.width / 2 - 120, 35);
                        click(screen, screen.width / 2 + 156, screen.height / 2 + 10);
                    }
                    else if (areaStep == 4) {
                        shot(mc, "air-skip");
                        click(screen, screen.width / 2 + 190, 56);
                    }
                    else if (areaStep == 5) shot(mc, "area-undo");
                    else if (areaStep == 6) {
                        click(screen, screen.width / 2 + 190, 35);
                        click(screen, screen.width / 2 + 85, 13);
                    }
                    else if (areaStep == 7) {
                        shot(mc, "palette");
                        if (!screen.charTyped('е', 0)) throw new AssertionError("palette search");
                        screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0, 0);
                        click(screen, screen.width / 2 - 86, screen.height / 2 - 4);
                    }
                    else if (areaStep == 8) click(screen, screen.width / 2 + 52, screen.height / 2 + 17);
                    else {
                        if (guardStep < 2) {
                            if (guardStep++ == 0) screen.keyPressed(256, 0, 0);
                            else {
                                shot(mc, "area-exit");
                                checkGuard(screen);
                                if (!screen.focusScope().equals("area")) throw new AssertionError("lost area");
                            }
                            ClientSmoke.stage = 4;
                            return;
                        }
                        shot(mc, "layer-fill");
                        click(screen, screen.width / 2 + 197, screen.height - 14);
                        System.out.println("Blueprint area editor PASSED");
                    }
                    areaStep++;
                    ClientSmoke.stage = 4;
                    return;
                }
                shot(mc, "work-2");
                int rotate = left + 4 + 42 + mc.font.width(UiFrame.tr("layers")) + 22;
                click(screen, rotate + 10, screen.height / 20 + 37);
                click(screen, rotate + 35, screen.height / 20 + 37);
                scale(mc, 3);
            }
            case 5 -> {
                if (contourStep < 2) {
                    if (contourStep == 1) shot(mc, "no-contours");
                    click(screen, left + 14, screen.height / 20 + 59);
                    contourStep++;
                    ClientSmoke.stage = 5;
                    return;
                }
                shot(mc, "work-3");
                click(screen, left + 12, screen.height / 20 + 10);
            }
            case 6 -> {
                shot(mc, "library-3");
                click(screen, left + (int) Math.round((screen.width - 2 * left) * .235) + 55, screen.height / 20 + 37);
            }
            case 7 -> {
                if (layerZoom < 2) {
                    shot(mc, layerZoom == 0 ? "layers-3" : "layers-far-3");
                    if (!screen.mouseScrolled(screen.width / 2, screen.height / 2, 0, layerZoom == 0 ? -5 : 8))
                        throw new AssertionError("Missed layer zoom");
                    layerZoom++;
                    ClientSmoke.stage = 7;
                    return;
                }
                shot(mc, "layers-near-3");
                scale(mc, 4);
            }
            case 8 -> {
                shot(mc, "compact-4");
                click(screen, left + 12, screen.height / 20 + 10);
            }
            case 9 -> {
                shot(mc, "tree-4");
                scale(mc, 3);
            }
            case 10 -> {
                int right = screen.width - left;
                int width = right - left;
                int x = right - (int) Math.round(width * .32) + 10;
                if (!screen.mouseClicked(x, screen.height / 20 + 61, 0))
                    throw new AssertionError("Missing material toggle");
            }
            case 11 -> {
                if (guardStep < 4) {
                    if (guardStep++ == 2) screen.keyPressed(256, 0, 0);
                    else checkGuard(screen);
                    ClientSmoke.stage = 11;
                    return;
                }
                shot(mc, "filtered-3");
                click(screen, left + (int) Math.round((screen.width - 2 * left) * .235) - 20, screen.height / 20 + 12);
            }
            case 12 -> {
                int right = screen.width - left - (int) Math.round((screen.width - 2 * left) * .34);
                click(screen, right - 46, screen.height / 20 + 12);
            }
            case 13 -> {
                shot(mc, "discard-3");
                click(screen, screen.width / 2 - 50, screen.height / 2 + 25);
            }
            case 14 -> {
                if (folderStep++ == 0) {
                    shot(mc, "import-3");
                    screen.pasteText(folderText);
                    ClientSmoke.stage = 14;
                    return;
                }
                if (folderStep == 2) {
                    shot(mc, "folder-import");
                    click(screen, left + 28, screen.height / 20 + 123);
                    ClientSmoke.stage = 14;
                    return;
                }
                if (folderStep == 3) {
                    shot(mc, "folder-selection");
                    click(screen, left + 36, screen.height - screen.height / 20 - 29);
                    ClientSmoke.stage = 14;
                    return;
                }
                var server = mc.getSingleplayerServer();
                var id = GadgetNBT.getUUID(mc.player.getMainHandItem());
                boolean saved = server.submit(() -> {
                    var c = Catalog.get(server, id);
                    var root = c.named("", "Железная дорога (2)");
                    if (root == null) return false;
                    var child = c.named(root.getString("id"), "Станция");
                    return child != null && c.named(child.getString("id"), "Вторая башня") != null
                            && c.named(child.getString("id"), "Башня") == null;
                }).join();
                if (!saved) throw new AssertionError("Folder selection did not persist");
                System.out.println("Blueprint folder selection PASSED");
            }
            case 15 -> {
                if (!openingFolder) {
                    shot(mc, "return-3");
                    click(screen, left + 25, screen.height / 20 + 77);
                    openingFolder = true;
                    ClientSmoke.stage = 15;
                    return;
                }
                shot(mc, "folder-3");
                scale(mc, 2);
                System.out.println("Blueprint layout PASSED");
                screen.onClose();
                mc.player.setXRot(32);
            }
        }
    }

    private static void checkGuard(LibraryScreen screen) {
        for (int button : new int[]{1, 2, 3, 4}) {
            screen.mouseClicked(screen.width / 2 - 50, screen.height / 2 + 25, button);
            if (!screen.focusScope().equals("exitDraft")) throw new AssertionError("unguarded exit " + button);
        }
        screen.keyPressed(258, 0, 1);
        screen.keyPressed(257, 0, 0);
        if (screen.focusScope().equals("exitDraft") || Minecraft.getInstance().screen != screen)
            throw new AssertionError("keyboard cancel");
    }

    private static void click(LibraryScreen screen, int x, int y) {
        if (!screen.mouseClicked(x, y, 0)) throw new AssertionError("Missed control at " + x + ", " + y);
        screen.mouseReleased(x, y, 0);
    }

    private static void scale(Minecraft mc, int value) {
        mc.options.guiScale().set(value);
        mc.resizeDisplay();
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, "review-" + name + ".png", mc.getMainRenderTarget(), System.out::println);
    }
}
