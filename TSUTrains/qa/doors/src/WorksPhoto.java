package dk.trains.wagon.infrastructure;

import dk.trains.readout.presentation.internal.client.WorksScreen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.GameType;

import java.util.HashSet;
import java.util.Set;

final class WorksPhoto extends Loop06 {
    static final boolean modular = Boolean.getBoolean("qa.modular");
    static final Set<String> seen = new HashSet<>();

    static void client(Minecraft mc, int n) {
        if (tram && mc.screen instanceof WorksScreen<?> screen) {
            int x = (screen.width - 316) / 2, y = (screen.height - 232) / 2;
            if (n >= 150 && seen.add("left")) {
                screen.mouseClicked(x + 15, y + 29, 0);
            }
            if (n >= 154 && seen.add("twin")) {
                screen.mouseClicked(x + 85, y + 105, 0);
            }
            if (n >= 159 && seen.add("bill")) {
                System.out.println("WORKS left=" + screen.getMenu().selected());
                Screenshot.grab(
                        mc.gameDirectory,
                        "works-bill.png",
                        mc.getMainRenderTarget(),
                        System.out::println);
            }
            if (n >= 160 && seen.add("right")) {
                screen.mouseClicked(x + 160, y + 29, 0);
            }
            if (n >= 164 && seen.add("wrap")) {
                System.out.println("WORKS right=" + screen.getMenu().selected());
            }
        }
        if (mc.screen instanceof WorksScreen && n > 164 && seen.add("buttons")) {
            for (int i :
                    new int[] {
                        modular
                                ? Works.Menu.MIX
                                : tram ? Stock.TRAM.ordinal() : Stock.TWIN.ordinal(),
                        16 + 11,
                        32 + 4,
                        48 + 3,
                        64 + 15,
                        80 + 14
                    }) {
                mc.gameMode.handleInventoryButtonClick(mc.player.containerMenu.containerId, i);
            }
        }
        if (extraGap > 0
                && modular
                && n >= 186
                && mc.screen instanceof WorksScreen<?> screen
                && seen.add("flat")) {
            screen.mouseClicked((screen.width - 316) / 2 + 265, (screen.height - 232) / 2 + 85, 0);
        }
        if (extraGap > 0 && modular && n >= 210 && mc.screen instanceof WorksScreen<?> screen) {
            if (!screen.getMenu().getCarried().isEmpty() && seen.add("insert")) {
                mc.gameMode.handleInventoryMouseClick(
                        screen.getMenu().containerId, 0, 0, ClickType.PICKUP, mc.player);
            }
            if (n >= 217 && seen.add("change")) {
                screen.mouseClicked(
                        (screen.width - 316) / 2 + 22, (screen.height - 232) / 2 + 84, 0);
            }
            if (n >= 224 && seen.add("join")) {
                screen.mouseClicked(
                        (screen.width - 316) / 2 + 36, (screen.height - 232) / 2 + 106, 0);
            }
            if (n >= 231 && seen.add("edited")) {
                Screenshot.grab(
                        mc.gameDirectory,
                        "works-edit.png",
                        mc.getMainRenderTarget(),
                        System.out::println);
            }
            if (n >= 236 && seen.add("apply")) {
                screen.mouseClicked(
                        (screen.width - 316) / 2 + 210, (screen.height - 232) / 2 + 212, 0);
            }
        }
        if (extraGap > 0 && modular && n >= 210) {
            n -= 36;
        }
        String view =
                n >= 64 && n < 73
                        ? "placed"
                        : n >= 100 && n < 113
                                ? "assembled"
                                : n >= 130 && n < 136
                                        ? "tank"
                                        : n >= 178 && n < 185
                                                ? "bench"
                                                : n >= 193 && n < 201
                                                        ? "interior"
                                                        : n >= 216 && n < 225
                                                                ? "station"
                                                                : n >= 227 && n < 235
                                                                        ? "detail"
                                                                        : n >= 142 && n < 147
                                                                                ? "empty"
                                                                                : null;
        if (view != null && seen.add(view)) {
            Screenshot.grab(
                    mc.gameDirectory,
                    "works-" + view + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
        }
        if (n >= 186 && mc.screen instanceof WorksScreen<?> screen && seen.add("section")) {
            screen.mouseClicked(screen.getGuiLeft() + 130, screen.getGuiTop() + 125, 0);
        }
        if (n >= 201 && mc.screen instanceof WorksScreen<?> screen && seen.add("craft")) {
            screen.mouseClicked((screen.width - 316) / 2 + 210, (screen.height - 232) / 2 + 212, 0);
        }
    }

    static void tick(ServerLevel l, ServerPlayer pl, int n) {
        if (n == 31 || n == 84) {
            pl.setGameMode(GameType.SPECTATOR);
            if (modular && n == 31 && (extraGap > 0 || Boolean.getBoolean("qa.straight"))) {
                Trip.camera(l, pl, 19, -55, -10, 0, -55, -10);
            } else if (modular && n == 31) {
                Trip.camera(l, pl, -20, -55, 11, 0, -55, 11);
            } else if (modular) {
                Trip.camera(l, pl, -12, -43, 3 + extraGap, 0, -55, 10 + extraGap);
            } else if (tram) {
                Trip.camera(l, pl, 19, -52, -15, 0, -55, -10);
            } else {
                Trip.camera(l, pl, -23, -50, -49, 0, -55, -31);
            }
        }
        if (n == 115) {
            if (tram) {
                Trip.camera(l, pl, -14, -54, -16, 0, -55, -10);
            } else {
                Trip.camera(l, pl, 22, -52, 17 + extraGap, 0, -55, 10 + extraGap);
            }
        }
        var pos = new BlockPos(6, -60, -10);
        if (n == 136) {
            var bench = Works.BLOCK.get();
            l.setBlockAndUpdate(pos, bench.defaultBlockState());
            bench.setPlacedBy(
                    l, pos, bench.defaultBlockState(), pl, Works.ITEM.get().getDefaultInstance());
            if (Works.Menu.hasMe()) {
                CablePhoto.wire(l, pl, pos);
                Trip.camera(l, pl, 9.5, -58.63, -6.8, 6.55, -59.5, -9.5);
            } else {
                Trip.camera(l, pl, 8.44, -57.95, -12.24, 6.5, -59.31, -9.5);
            }
        }
        if (n == 148) {
            pl.setGameMode(GameType.CREATIVE);
            pl.teleportTo(l, 8, -60, -12, 32, 28);
            Works.BLOCK.get().useWithoutItem(l.getBlockState(pos.east()), l, pos.east(), pl, null);
        }
        if (n == 209) {
            var result = pl.containerMenu.getCarried();
            System.out.println("WORKS output=" + result + " paint=" + Livery.of(result));
            if ((modular && extraGap > 0 && !CargoEngine.straight(result))
                    || (modular
                            ? !new Sections(Sections.initial()).equals(Sections.of(result))
                            : Works.stock(result) != (tram ? Stock.TRAM : Stock.TWIN))
                    || Livery.of(result).stripe() != DyeColor.YELLOW) {
                throw new IllegalStateException("Workbench sync failed");
            }
        }
        if (extraGap > 0 && modular && n >= 209) {
            if (n < 245) {
                return;
            }
            n -= 36;
            if (n == 209) {
                var result = pl.containerMenu.getCarried();
                if (!new Sections(Sections.initial()).cycle(0).toggle(0).equals(Sections.of(result))
                        || !CargoEngine.straight(result)) {
                    throw new IllegalStateException("Workbench reconfiguration failed");
                }
                System.out.println("WORKS changed=" + Sections.of(result));
            }
        }
        if (n == 209) {
            pl.closeContainer();
            pl.setGameMode(GameType.SPECTATOR);
            Trip.camera(l, pl, 8.44, -57.95, -12.24, 6.5, -59.31, -9.5);
        }
        if (n == 223) {
            if (Works.Menu.hasMe()) {
                Trip.camera(l, pl, 9.6, -59.13, -7.65, 7.2, -59.50, -9.42);
            } else {
                Trip.camera(l, pl, 5.65, -58.68, -12.03, 6.5, -59.29, -9.5);
            }
        }
        if (n == 239) {
            BerPhoto.finished = true;
        }
    }
}
