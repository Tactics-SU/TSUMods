package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.blockentities.TemplateManagerBE;
import com.direwolf20.buildinggadgets2.common.containers.TemplateManagerContainer;
import com.direwolf20.buildinggadgets2.common.network.data.UpdateTemplateManagerPayload;
import com.direwolf20.buildinggadgets2.common.worlddata.*;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.client.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

@EventBusSubscriber(modid = Blueprint.ID, value = Dist.CLIENT)
public class ClientSmoke {
    static volatile int stage;
    static int ticks;
    static BlockPos pos;
    static final String LONG = "Четырёхполосная дорога с разделительной полосой и тротуарами";

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (stage == 24) {
            if (++ticks % 20 == 0) mc.stop();
            return;
        }
        if (mc.getOverlay() != null || ++ticks % 20 != 0) return;
        System.out.println("Blueprint smoke stage " + stage + " " + mc.screen);
        if (ticks > 1500
                || mc.screen instanceof net.minecraft.client.gui.screens.DisconnectedScreen) {
            throw new AssertionError("Client scenario stalled or disconnected at stage " + stage);
        }
        if (stage == 0 && mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen) {
            mc.screen.onClose();
            return;
        }
        if (stage == 0 && mc.screen instanceof TitleScreen) {
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            stage++;
            var settings =
                    new LevelSettings(
                            "Blueprint QA",
                            GameType.CREATIVE,
                            false,
                            Difficulty.PEACEFUL,
                            true,
                            new GameRules(),
                            WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows()
                    .createFreshLevel(
                            "QA-" + System.currentTimeMillis(),
                            settings,
                            new WorldOptions(1337, false, false),
                            regs ->
                                    regs.registryOrThrow(Registries.WORLD_PRESET)
                                            .getOrThrow(Boolean.getBoolean("blueprint.natural") ? WorldPresets.NORMAL : WorldPresets.FLAT)
                                            .createWorldDimensions(),
                            mc.screen);
            return;
        }
        if (stage == 0) return;
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return;
        // Каждый шаг выполняется только после появления ожидаемого экрана.
        // Сценарии разделяют мир и последовательно передают один гаджет.
        if (Boolean.getBoolean("blueprint.mirror")) {
            MirrorSmoke.run(mc);
            return;
        }
        if (Boolean.getBoolean("blueprint.natural")) {
            NaturalTerrainSmoke.run(mc);
            return;
        }
        if (Boolean.getBoolean("blueprint.terrain")) {
            TerrainSmoke.run(mc);
            return;
        }
        if (Boolean.getBoolean("blueprint.offset")) {
            OffsetSmoke.run(mc);
            return;
        }
        if (Boolean.getBoolean("blueprint.bounds")) {
            BoundsSmoke.run(mc);
            return;
        }
        if (Boolean.getBoolean("blueprint.ui")) {
            LayoutSmoke.run(mc);
            return;
        }
        if (Boolean.getBoolean("blueprint.decor")) {
            DecorSmoke.run(mc);
            return;
        }
        if (Boolean.getBoolean("blueprint.rails")) {
            RailSmoke.run(mc);
            return;
        }
        switch (stage) {
            case 1, 2, 3, 4, 5, 6, 7, 8, 9, 101 -> manager(mc);
            case 10, 11, 12, 13, 14, 15 -> gadgetAndScale(mc);
            case 16, 17, 18, 19, 20, 102, 103, 104 -> inventoryAndConflict(mc);
            case 21, 22, 23, 105 -> management(mc);
            case 106, 107, 108, 109, 110, 111, 112 -> folders(mc);
            case 113, 114, 115, 116 -> exchange(mc);
            case 118, 119, 120, 121, 122, 123, 124 -> namedImport(mc);
            case 125, 126, 127, 128, 129, 130 -> materialFilter(mc);
            default -> throw new IllegalStateException("Unknown test stage " + stage);
        }
    }

    private static void manager(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (stage == 1 && mc.screen == null) {
            stage++;
            server.execute(
                    () -> {
                        var p = server.getPlayerList().getPlayer(id);
                        pos = p.blockPosition().east(2);
                        p.level()
                                .setBlockAndUpdate(
                                        pos,
                                        Registration.TemplateManager.get().defaultBlockState());
                        var be = (TemplateManagerBE) p.level().getBlockEntity(pos);
                        be.itemHandler.setStackInSlot(
                                0,
                                new ItemStack(
                                        BuiltInRegistries.ITEM.get(
                                                ResourceLocation.parse(
                                                        "blueprint_gadget:blueprint_gadget"))));
                        be.itemHandler.setStackInSlot(
                                1, template(BG2Data.get(server.overworld()), true));
                        stage = 101;
                    });
        } else if (stage == 101 && mc.level.getBlockEntity(pos) instanceof TemplateManagerBE) {
            stage = 2;
            server.execute(
                    () -> {
                        var p = server.getPlayerList().getPlayer(id);
                        p.openMenu(
                                (TemplateManagerBE) p.level().getBlockEntity(pos),
                                buf -> buf.writeBlockPos(pos));
                    });
        } else if (stage == 2 || stage == 5 || stage == 8) {
            if (!(mc.player.containerMenu instanceof TemplateManagerContainer)) return;
            PacketDistributor.sendToServer(
                    new UpdateTemplateManagerPayload(pos, stage == 8 ? 0 : 1, ""));
            stage++;
        } else if (stage == 3 || stage == 6 || stage == 9) {
            if (!(mc.screen instanceof LibraryScreen screen)) return;
            screen.mouseClicked(modelRight(screen) - 25, screen.height - screen.height / 20 - 13, 0);
            stage++;
        } else if (stage == 4 || stage == 7) {
            if (mc.screen instanceof LibraryScreen) return;
            boolean paper = stage == 7;
            server.execute(
                    () ->
                            server.getPlayerList()
                                    .getPlayer(id)
                                    .containerMenu
                                    .getSlot(1)
                                    .set(
                                            paper
                                                    ? new ItemStack(Items.PAPER)
                                                    : template(
                                                            BG2Data.get(server.overworld()),
                                                            false)));
            stage++;
        }
    }

    private static int modelRight(LibraryScreen screen) {
        int margin = screen.width / 20;
        var panels = PanelLayout.calculate(screen.width - 2 * margin, PanelLayout.Page.LIBRARY, false, 0, 0);
        return screen.width - margin - panels.materials();
    }

    private static void gadgetAndScale(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (stage == 10 && !(mc.screen instanceof LibraryScreen)) {
            var bottom = mc.player.containerMenu.getSlot(1).getItem();
            if (!bottom.is(Registration.Template.get()))
                throw new IllegalStateException("Export failed");
            mc.player.closeContainer();
            server.execute(
                    () -> {
                        var p = server.getPlayerList().getPlayer(id);
                        var be = (TemplateManagerBE) p.level().getBlockEntity(pos);
                        var tool = be.itemHandler.extractItem(0, 1, false);
                        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
                        p.teleportTo(p.getX(), p.getY() + 3, p.getZ());
                        p.connection.teleport(p.getX(), p.getY(), p.getZ(), 0, 44);
                        Library.open(p, tool, 2);
                    });
            stage++;
        } else if (stage == 11 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(screen.width * .17, screen.height / 20 + 98, 0);
            stage++;
        } else if (stage == 12 || stage == 13) {
            Screenshot.grab(
                    mc.gameDirectory,
                    "scale-" + (stage == 12 ? 2 : 1) + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
            if (stage == 12) {
                mc.options.guiScale().set(1);
                mc.resizeDisplay();
            }
            stage++;
        } else if (stage == 14 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(modelRight(screen) - 25, screen.height - screen.height / 20 - 13, 0);
            stage++;
        } else if (stage == 15 && mc.screen == null) {
            var stack = mc.player.getMainHandItem();
            if (!LONG.equals(GadgetNBT.getTemplateName(stack)))
                throw new IllegalStateException("Selection failed");
            var list = BG2DataClient.getLookupFromUUID(GadgetNBT.getUUID(stack));
            if (list == null || list.size() != 45) return;
            System.out.println(
                    "Blueprint smoke PASSED: two loads, export, selection and BG2 cache");
            Screenshot.grab(
                    mc.gameDirectory,
                    "hologram.png",
                    mc.getMainRenderTarget(),
                    System.out::println);
            stage++;
        }
    }

    private static void inventoryAndConflict(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (stage == 16) {
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
            server.execute(
                    () -> {
                        var p = server.getPlayerList().getPlayer(id);
                        var bg = BG2Data.get(server.overworld());
                        var fromFriend = template(bg, false);
                        GadgetNBT.setTemplateName(fromFriend, "Пешеходный мост");
                        var gold = template(bg, true);
                        var single = new ArrayList<StatePos>();
                        single.add(
                                new StatePos(Blocks.GOLD_BLOCK.defaultBlockState(), BlockPos.ZERO));
                        bg.addToCopyPaste(GadgetNBT.getUUID(gold), single);
                        p.getInventory().setItem(1, gold);
                        p.getInventory().setItem(2, fromFriend);
                        p.getInventory().setItem(3, new ItemStack(Registration.Redprint.get()));
                        Library.open(p, p.getMainHandItem(), 2);
                    });
            stage++;
        } else if (stage == 17 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(modelRight(screen) - 46, screen.height / 20 + 12, 0);
            stage = 18;
        } else if (stage == 18 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(screen.width * .16, screen.height * .05 + 65, 0);
            stage = 102;
        } else if (stage == 102 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(modelRight(screen) - 25, screen.height - screen.height / 20 - 13, 0);
            stage++;
        } else if (stage == 103 && mc.screen instanceof LibraryScreen screen) {
            Screenshot.grab(
                    mc.gameDirectory,
                    "conflict.png",
                    mc.getMainRenderTarget(),
                    System.out::println);
            screen.mouseClicked(screen.width / 2 + 50, screen.height / 2 + 27, 0);
            stage++;
        } else if (stage == 104 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(screen.width * .16, screen.height / 20 + 108, 0);
            stage = 19;
        } else if (stage == 19 && mc.screen instanceof LibraryScreen screen) {
            Screenshot.grab(
                    mc.gameDirectory,
                    "inventory.png",
                    mc.getMainRenderTarget(),
                    System.out::println);
            screen.mouseClicked(modelRight(screen) - 25, screen.height - screen.height / 20 - 13, 0);
            stage++;
        } else if (stage == 20 && mc.screen == null) {
            var stack = mc.player.getMainHandItem();
            var original = mc.player.getInventory().getItem(2);
            if (!original.is(Registration.Template.get())
                    || !"Пешеходный мост".equals(GadgetNBT.getTemplateName(stack))
                    || !GadgetNBT.getTemplateName(original)
                            .equals(GadgetNBT.getTemplateName(stack)))
                throw new IllegalStateException("Inventory import or original preservation failed");
            var list = BG2DataClient.getLookupFromUUID(GadgetNBT.getUUID(stack));
            if (list == null || list.size() != 18) return;
            System.out.println(
                    "Blueprint inventory PASSED: selected second template, original intact, BG2"
                            + " cache updated");
            Screenshot.grab(
                    mc.gameDirectory,
                    "imported.png",
                    mc.getMainRenderTarget(),
                    System.out::println);
            server.execute(
                    () -> {
                        var p = server.getPlayerList().getPlayer(id);
                        Library.open(p, p.getMainHandItem(), 2);
                    });
            stage++;
        }
    }

    private static void management(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (stage == 21 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(screen.width * .16, screen.height - screen.height / 20 - 11, 0);
            stage++;
        } else if (stage == 22 && mc.screen instanceof LibraryScreen screen) {
            Screenshot.grab(
                    mc.gameDirectory, "manage.png", mc.getMainRenderTarget(), System.out::println);
            screen.mouseClicked(screen.width / 2 - 50, screen.height / 2 - 15, 0);
            stage++;
        } else if (stage == 23 && mc.screen instanceof LibraryScreen screen) {
            for (char ch : "Новый мост".toCharArray()) screen.charTyped(ch, 0);
            screen.keyPressed(257, 0, 0);
            stage = 105;
        } else if (stage == 105) {
            if (!"Новый мост".equals(GadgetNBT.getTemplateName(mc.player.getMainHandItem())))
                return;
            System.out.println("Blueprint management PASSED");
            mc.screen.onClose();
            server.execute(
                    () -> {
                        var p = server.getPlayerList().getPlayer(id);
                        var tool = p.getMainHandItem();
                        var catalog = Catalog.get(server, GadgetNBT.getUUID(tool));
                        String parent = "";
                        for (String name : List.of("Город", "Мосты")) {
                            var folder = catalog.create(parent, name, true);
                            parent = folder.getString("id");
                            catalog.rows.put(parent, folder);
                        }
                        catalog.move(catalog.named("", "Новый мост"), parent);
                        catalog.setDirty();
                        Library.open(p, tool, 2);
                    });
            stage = 106;
        }
    }

    private static void folders(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (stage >= 106 && stage <= 109 && mc.screen instanceof LibraryScreen screen) {
            if (stage == 108)
                Screenshot.grab(
                        mc.gameDirectory,
                        "tree.png",
                        mc.getMainRenderTarget(),
                        System.out::println);
            int y = screen.height / 20 + (stage == 106 ? 75 : stage == 109 ? 88 : 108);
            screen.mouseClicked(screen.width * .16, y, 0);
            stage++;
        } else if (stage == 110 && mc.screen instanceof LibraryScreen screen) {
            Screenshot.grab(
                    mc.gameDirectory,
                    "collapsed.png",
                    mc.getMainRenderTarget(),
                    System.out::println);
            screen.mouseClicked(screen.width * .16, screen.height / 20 + 98, 0);
            stage++;
        } else if (stage == 111 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(modelRight(screen) - 25, screen.height - screen.height / 20 - 13, 0);
            stage++;
        } else if (stage == 112 && mc.screen == null) {
            if (!"Мост".equals(GadgetNBT.getTemplateName(mc.player.getMainHandItem())))
                throw new IllegalStateException("Tree collapse failed");
            System.out.println("Blueprint tree PASSED");
            server.execute(
                    () -> {
                        var p = server.getPlayerList().getPlayer(id);
                        var bg = BG2Data.get(server.overworld());
                        var gadget = new ItemStack(Registration.CopyPaste_Gadget.get());
                        // A fresh Copy-Paste Gadget has no template name.
                        GadgetNBT.setCopyUUID(gadget);
                        var arch = new ArrayList<StatePos>();
                        for (var point :
                                BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(4, 3, 0))) {
                            var block =
                                    point.getY() == 3 || point.getX() == 0 || point.getX() == 4
                                            ? Blocks.STONE_BRICKS
                                            : Blocks.AIR;
                            arch.add(new StatePos(block.defaultBlockState(), point.immutable()));
                        }
                        bg.addToCopyPaste(GadgetNBT.getUUID(gadget), arch);
                        p.getInventory().setItem(4, gadget);
                        p.getInventory().setItem(5, new ItemStack(p.getMainHandItem().getItem()));
                        Library.open(p, p.getMainHandItem(), 2);
                    });
            stage++;
        }
    }

    private static void exchange(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (stage == 113 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(screen.width * .16, screen.height - screen.height / 20 - 11, 0);
            stage++;
        } else if ((stage == 114 || stage == 115) && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(screen.width / 2 - 50, screen.height / 2 + 26, 0);
            stage++;
        } else if (stage == 116 && mc.screen == null) {
            var gift = mc.player.getInventory().getItem(6);
            if (!gift.is(Registration.Template.get())
                    || !"Мост".equals(GadgetNBT.getTemplateName(gift)))
                throw new IllegalStateException("Inventory export failed");
            System.out.println("Blueprint exchange PASSED");
            server.execute(
                    () -> {
                        var p = server.getPlayerList().getPlayer(id);
                        Library.open(p, p.getMainHandItem(), 2);
                    });
            stage = 118;
        }
    }

    private static void namedImport(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (stage == 118 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(modelRight(screen) - 46, screen.height / 20 + 12, 0);
            stage++;
        } else if (stage == 119 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(screen.width * .16, screen.height / 20 + 134, 0);
            stage++;
        } else if (stage == 120 && mc.screen instanceof LibraryScreen screen) {
            Screenshot.grab(
                    mc.gameDirectory, "device.png", mc.getMainRenderTarget(), System.out::println);
            screen.mouseClicked(modelRight(screen) - 25, screen.height - screen.height / 20 - 13, 0);
            stage++;
        } else if (stage == 121 && mc.screen instanceof LibraryScreen screen) {
            screen.keyPressed(257, 0, 0);
            screen.charTyped(' ', 0);
            screen.mouseClicked(screen.width / 2 - 50, screen.height / 2 + 26, 0);
            screen.keyPressed(257, 0, 0);
            stage++;
        } else if (stage == 122 && mc.screen instanceof LibraryScreen screen) {
            for (char ch : "Арка".toCharArray()) screen.charTyped(ch, 0);
            stage++;
        } else if (stage == 123 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(screen.width / 2 - 50, screen.height / 2 + 26, 0);
            stage++;
        } else if (stage == 124 && mc.screen == null) {
            if (!"Арка".equals(GadgetNBT.getTemplateName(mc.player.getMainHandItem())))
                throw new IllegalStateException("Gadget import failed");
            if (!GadgetNBT.getTemplateName(mc.player.getInventory().getItem(4)).isBlank())
                throw new IllegalStateException("Source renamed");
            System.out.println("Blueprint required name PASSED");
            System.out.println("Blueprint device PASSED");
            server.execute(
                    () -> {
                        var p = server.getPlayerList().getPlayer(id);
                        var tool = p.getMainHandItem();
                        var catalog = Catalog.get(server, GadgetNBT.getUUID(tool));
                        var room = catalog.create("", "1 · Мастерская", false);
                        var blocks = new ArrayList<StatePos>();
                        for (var point :
                                BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(8, 3, 6))) {
                            int x = point.getX(), y = point.getY(), z = point.getZ();
                            var block = Blocks.AIR;
                            if (y == 0) block = Blocks.OAK_PLANKS;
                            else if (z == 0 || x == 8 || (x == 0 && z < 2) || (z == 6 && x >= 6))
                                block = Blocks.STONE_BRICKS;
                            else if (y == 1) {
                                if (z == 1 && x >= 2 && x <= 5) block = Blocks.FURNACE;
                                else if (z == 3 && (x == 6 || x == 7))
                                    block = Blocks.CRAFTING_TABLE;
                                else if ((z == 5 && (x == 1 || x == 4 || x == 7))
                                        || (z == 2 && (x == 1 || x == 5 || x == 7)))
                                    block = Blocks.TORCH;
                            }
                            var state = block.defaultBlockState();
                            if (block == Blocks.FURNACE)
                                state =
                                        state.setValue(
                                                net.minecraft.world.level.block.FurnaceBlock.FACING,
                                                net.minecraft.core.Direction.SOUTH);
                            blocks.add(new StatePos(state, point.immutable()));
                        }
                        try {
                            catalog.store(room, BG2Data.statePosListToNBTMapArray(blocks));
                            catalog.rows.put(room.getString("id"), room);
                            catalog.setDirty();
                        } catch (java.io.IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                        Library.open(p, tool, 2);
                    });
            stage = 125;
        }
    }

    private static void materialFilter(Minecraft mc) {
        if (stage == 125 && mc.screen instanceof LibraryScreen screen) {
            screen.mouseClicked(screen.width * .16, screen.height / 20 + 98, 0);
            stage++;
        } else if (stage >= 126 && stage <= 128 && mc.screen instanceof LibraryScreen screen) {
            if (stage == 126)
                Screenshot.grab(
                        mc.gameDirectory,
                        "room.png",
                        mc.getMainRenderTarget(),
                        System.out::println);
            screen.mouseClicked(
                    screen.width * .81, screen.height / 20 + 63 + 27 * (stage - 124), 0);
            stage++;
        } else if (stage == 129 && mc.screen instanceof LibraryScreen screen) {
            Screenshot.grab(
                    mc.gameDirectory, "shell.png", mc.getMainRenderTarget(), System.out::println);
            screen.mouseClicked(modelRight(screen) - 25, screen.height - screen.height / 20 - 13, 0);
            stage++;
        } else if (stage == 130 && mc.screen == null) {
            var tool = mc.player.getMainHandItem();
            var model = BG2DataClient.getLookupFromUUID(GadgetNBT.getUUID(tool));
            if (model == null || model.size() != 252) return;
            if (model.stream()
                    .anyMatch(
                            cell ->
                                    !cell.state.isAir()
                                            && !cell.state.is(Blocks.STONE_BRICKS)
                                            && !cell.state.is(Blocks.OAK_PLANKS)))
                throw new IllegalStateException("Filtered blocks leaked into hologram");
            if (model.stream().filter(cell -> !cell.state.isAir()).count() != 117)
                throw new IllegalStateException("Wrong shell size");
            System.out.println("Blueprint material filter PASSED");
            stage = 24;
        }
    }

    private static ItemStack template(BG2Data bg, boolean road) {
        var stack = new ItemStack(Registration.Template.get());
        GadgetNBT.setTemplateName(stack, road ? LONG : "Мост");
        GadgetNBT.setCopyUUID(stack);
        var list = new ArrayList<StatePos>();
        for (var point : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(road ? 4 : 1, 0, 8)))
            list.add(
                    new StatePos(
                            (!road
                                            ? Blocks.OAK_PLANKS
                                            : point.getX() == 2
                                                    ? Blocks.WHITE_CONCRETE
                                                    : Blocks.STONE)
                                    .defaultBlockState(),
                            point.immutable()));
        bg.addToCopyPaste(GadgetNBT.getUUID(stack), list);
        return stack;
    }
}
