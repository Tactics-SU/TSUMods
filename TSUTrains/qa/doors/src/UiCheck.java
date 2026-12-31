package dk.trains.wagon.infrastructure;

import dk.trains.readout.presentation.internal.client.BinScreen;
import dk.trains.readout.presentation.internal.client.ClientConfig;
import dk.trains.readout.presentation.internal.client.GoodsScreen;
import dk.trains.readout.presentation.internal.client.TankScreen;
import dk.trains.readout.presentation.internal.client.WorksScreen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class UiCheck {
    private static int frame;
    private static boolean capture;
    private static int goodsClicks, workbenchClicks;

    static void client(Minecraft mc, int n) {
        if (n < 15) {
            return;
        }
        if (capture) {
            Screenshot.grab(
                    mc.gameDirectory,
                    "ui-" + frame + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
            System.out.println("UI OK " + frame + " " + mc.screen.width + "x" + mc.screen.height);
            if (mc.screen instanceof GoodsScreen<?> screen) {
                int left = screen.getGuiLeft();
                int x = screen.width - left - 38;
                int y = screen.getGuiTop() + 9;
                if (!screen.mouseClicked(x, y, 0) || screen.getGuiLeft() <= left) {
                    throw new IllegalStateException("Goods grid size switch failed");
                }
                screen.mouseReleased(x, y, 0);
                goodsClicks++;
                System.out.println("UI goods switch OK " + frame);
            }
            if (mc.screen instanceof WorksScreen<?> screen) {
                if (!screen.mouseClicked(screen.getGuiLeft() + 210, screen.getGuiTop() + 41, 0)) {
                    throw new IllegalStateException("Paint zone selection failed");
                }
                workbenchClicks++;
                System.out.println("UI workbench click OK " + frame);
            }
            capture = false;
            return;
        }
        if (frame >= 8) {
            if (goodsClicks != 2 || workbenchClicks != 2) {
                throw new IllegalStateException("Expected both screen interactions at both scales");
            }
            try {
                Files.writeString(Path.of("ui.ok"), "8 screens, 4 clicks");
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            mc.stop();
            return;
        }
        mc.options.hideGui = false;
        mc.options.guiScale().set(frame < 4 ? 2 : 3);
        mc.resizeDisplay();
        var inv = mc.player.getInventory();
        switch (frame++ % 4) {
            case 0 -> {
                var bins = new Bin.Load[4];
                for (int i = 0; i < 4; i++) {
                    bins[i] =
                            new Bin.Load(
                                    2500000,
                                    new ItemStack(Items.STONE),
                                    new int[] {1, 1234567, 2500000, 10000000}[i]);
                }
                mc.setScreen(
                        new BinScreen<>(
                                new BinMenu(1, inv, bins, 1, p -> true),
                                inv,
                                Component.literal("Хранилище")));
            }
            case 1 -> {
                var tanks = new FluidTank[4];
                for (int i = 0; i < 4; i++) {
                    tanks[i] = new FluidTank(250000000);
                }
                var menu = new TankMenu(2, inv, tanks, 1, p -> true);
                for (int i = 0; i < 4; i++) {
                    menu.updateFluid(
                            i,
                            new FluidStack(
                                    Fluids.WATER,
                                    new int[] {1, 123456789, 250000000, 1000000000}[i]));
                }
                mc.setScreen(new TankScreen<>(menu, inv, Component.literal("Цистерна")));
            }
            case 2 -> {
                ClientConfig.selectGoodsSize(GoodsScreen.Size.L);
                var loads = new Goods.Load[4];
                for (int i = 0; i < 4; i++) {
                    loads[i] = new Goods.Load(1024, List.of(), 8);
                }
                var menu = new GoodsMenu(3, inv, loads, 0, p -> true);
                for (int i = 0; i < menu.sectionSize(); i++) {
                    loads[0].setStackInSlot(i, new ItemStack(Items.DIAMOND, 64));
                }
                mc.setScreen(new GoodsScreen<>(menu, inv, Component.literal("Товарный вагон")));
            }
            case 3 -> {
                var menu = new Works.Menu(4, inv, ContainerLevelAccess.NULL);
                if (!menu.clickMenuButton(mc.player, Works.Menu.MIX) || menu.layout() == null) {
                    throw new IllegalStateException("Mixed wagon selection failed");
                }
                System.out.println("UI mixed wagon OK " + frame);
                mc.setScreen(
                        new WorksScreen<>(menu, inv, Component.literal("Вагоносборочный станок")));
            }
        }
        capture = true;
    }
}
