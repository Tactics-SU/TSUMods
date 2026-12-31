package dk.trains.wagon.infrastructure;

import appeng.api.config.Actionable;
import appeng.api.features.GridLinkables;
import appeng.api.implementations.items.IAEItemPowerStorage;
import appeng.api.networking.GridFlags;
import appeng.api.networking.GridHelper;
import appeng.api.networking.pathing.ControllerState;
import appeng.api.networking.security.IActionSource;
import appeng.api.orientation.BlockOrientation;
import appeng.api.orientation.RelativeSide;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.util.AEColor;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;

import com.mojang.authlib.GameProfile;

import de.mari_023.ae2wtlib.api.AE2wtlibComponents;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("tsutrains")
@PrefixGameTestTemplate(false)
public class WorksMeTests {
    @GameTest(template = "empty", batch = "controller_conflict", timeoutTicks = 500)
    public static void oppositeEnds(GameTestHelper h) {
        var level = h.getLevel();
        var player = h.makeMockPlayer(GameType.CREATIVE);
        var bench = h.absolutePos(new BlockPos(6, 8, 6));
        var state = Works.BLOCK.get().defaultBlockState();
        level.setBlockAndUpdate(bench, state);
        Works.BLOCK
                .get()
                .setPlacedBy(level, bench, state, player, Works.ITEM.get().getDefaultInstance());
        for (var side : new Direction[] {Direction.EAST, Direction.WEST}) {
            var cable =
                    PartHelper.getOrPlacePartHost(level, bench.relative(side, 2), false, player);
            cable.addPart(AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT), null, player);
            level.setBlockAndUpdate(
                    bench.relative(side, 3),
                    AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        }
        h.runAfterDelay(
                80,
                () -> {
                    var node = GridHelper.getExposedNode(level, bench, Direction.DOWN);
                    var east = GridHelper.getExposedNode(level, bench.east(3), Direction.WEST);
                    var west = GridHelper.getExposedNode(level, bench.west(3), Direction.EAST);
                    h.assertTrue(
                            node.isActive()
                                    && east.getGrid() == node.getGrid()
                                    && west.getGrid() == node.getGrid(),
                            "ad hoc network");
                    level.setBlockAndUpdate(
                            bench.east(3).above(), AEBlocks.CONTROLLER.block().defaultBlockState());
                    h.runAfterDelay(
                            80,
                            () -> {
                                h.assertTrue(
                                        node.isActive()
                                                && node.getGrid()
                                                                .getPathingService()
                                                                .getControllerState()
                                                        == ControllerState.CONTROLLER_ONLINE,
                                        "one controller");
                                level.setBlockAndUpdate(
                                        bench.west(3).above(),
                                        AEBlocks.CONTROLLER.block().defaultBlockState());
                                h.runAfterDelay(
                                        80,
                                        () -> {
                                            var conflict =
                                                    node.getGrid()
                                                            .getPathingService()
                                                            .getControllerState();
                                            System.out.println(
                                                    "WORKS opposite cables: "
                                                            + conflict
                                                            + " active="
                                                            + node.isActive());
                                            h.assertTrue(
                                                    conflict == ControllerState.CONTROLLER_CONFLICT
                                                            && !node.isActive(),
                                                    "two controllers");
                                            level.removeBlock(bench.west(2), false);
                                            h.runAfterDelay(
                                                    80,
                                                    () -> {
                                                        h.assertTrue(
                                                                node.isActive()
                                                                        && west.getGrid()
                                                                                != east.getGrid()
                                                                        && west.isActive()
                                                                        && east.isActive(),
                                                                "split restores operation");
                                                        h.succeed();
                                                    });
                                        });
                            });
                });
    }

    @GameTest(template = "empty", batch = "two_grids", timeoutTicks = 300)
    public static void twoGrids(GameTestHelper h) {
        var level = h.getLevel();
        var player =
                new FakePlayer(level, new GameProfile(UUID.randomUUID(), "TrainME")) {
                    @Override
                    public boolean hasDisconnected() {
                        return false;
                    }
                };
        player.setGameMode(GameType.SURVIVAL);
        var inv = player.getInventory();
        var bench = h.absolutePos(new BlockPos(4, 8, 4));
        player.setPos(bench.getCenter().add(0, 1, -2));
        var state = Works.BLOCK.get().defaultBlockState();
        level.setBlockAndUpdate(bench, state);
        Works.BLOCK
                .get()
                .setPlacedBy(level, bench, state, player, Works.ITEM.get().getDefaultInstance());
        var menu = new Works.Menu(1, inv, ContainerLevelAccess.create(level, bench));
        var drivePos = bench.below(2);
        level.setBlockAndUpdate(drivePos, AEBlocks.DRIVE.block().defaultBlockState());
        level.setBlockAndUpdate(
                drivePos.below(), AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        var reference = drivePos.east();
        level.setBlockAndUpdate(reference, AEBlocks.INTERFACE.block().defaultBlockState());
        var local = (DriveBlockEntity) level.getBlockEntity(drivePos);
        local.getInternalInventory().setItemDirect(0, AEItems.ITEM_CELL_64K.stack());
        var host = PartHelper.getOrPlacePartHost(level, bench.below(), false, player);
        h.assertTrue(
                host != null
                        && host.addPart(AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT), null, player)
                                != null,
                "cable");
        // Every exterior connection except the front and work surface.
        for (int i = -1; i <= 1; i++) {
            var cell = bench.east(i);
            for (var side : Direction.values()) {
                if (side == Direction.NORTH
                        || side == Direction.UP
                        || side == Direction.WEST && i != -1
                        || side == Direction.EAST && i != 1
                        || side == Direction.DOWN && i == 0) {
                    continue;
                }
                var cable =
                        PartHelper.getOrPlacePartHost(level, cell.relative(side), false, player);
                h.assertTrue(
                        cable.addPart(AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT), null, player)
                                != null,
                        "wire " + i + " " + side);
            }
        }
        var pos = bench.south(5);
        var ap = AEBlocks.WIRELESS_ACCESS_POINT.block().defaultBlockState();
        var back = BlockOrientation.get(ap).getSide(RelativeSide.BACK);
        var other = back.getAxis().isVertical() ? pos.east() : pos.above();
        var access = pos.relative(back.getOpposite());
        level.setBlockAndUpdate(other, AEBlocks.DRIVE.block().defaultBlockState());
        level.setBlockAndUpdate(pos, AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        level.setBlockAndUpdate(access, ap);
        var remote = (DriveBlockEntity) level.getBlockEntity(other);
        remote.getInternalInventory().setItemDirect(0, AEItems.ITEM_CELL_64K.stack());
        var terminal = AEItems.WIRELESS_CRAFTING_TERMINAL.stack();
        GridLinkables.get(terminal.getItem())
                .link(terminal, GlobalPos.of(level.dimension(), access));
        ((IAEItemPowerStorage) terminal.getItem())
                .injectAEPower(terminal, 50000, Actionable.MODULATE);
        h.runAfterDelay(
                100,
                () -> {
                    var a = local.getMainNode().getGrid().getStorageService().getInventory();
                    var b = remote.getMainNode().getGrid().getStorageService().getInventory();
                    var source = IActionSource.ofPlayer(player);
                    menu.clickMenuButton(player, Stock.GOODS.ordinal());
                    var bill = menu.cost();
                    var node = GridHelper.getExposedNode(level, bench, Direction.DOWN);
                    for (int i = -1; i <= 1; i++) {
                        var cell = bench.east(i);
                        var cabinet = (Works.Display) level.getBlockEntity(cell);
                        var port = GridHelper.getExposedNode(level, cell, Direction.DOWN);
                        h.assertTrue(
                                port != null && port.getGrid() == node.getGrid(),
                                "linked wing " + i);
                        h.assertTrue(
                                GridHelper.getExposedNode(level, cell, Direction.UP) == null
                                        && GridHelper.getExposedNode(level, cell, Direction.NORTH)
                                                == null,
                                "blocked faces");
                        h.assertTrue(
                                cabinet.connected(Direction.DOWN)
                                        && cabinet.connected(Direction.SOUTH)
                                        && cabinet.connected(Direction.WEST) == (i == -1)
                                        && cabinet.connected(Direction.EAST) == (i == 1),
                                "socket mask " + i + " " + cabinet.connectionMask());
                        if (i != 0) {
                            h.assertTrue(
                                    port.getIdlePowerUsage() == 0
                                            && !port.hasFlag(GridFlags.REQUIRE_CHANNEL),
                                    "passive wing");
                        }
                    }
                    var standard = GridHelper.getExposedNode(level, reference, Direction.WEST);
                    h.assertTrue(
                            node != null
                                    && node.isActive()
                                    && standard != null
                                    && standard.isActive()
                                    && node.hasFlag(GridFlags.REQUIRE_CHANNEL)
                                    && node.getIdlePowerUsage() == standard.getIdlePowerUsage(),
                            "same demand as ME interface");
                    System.out.println(
                            "WORKS ME interface="
                                    + standard.getIdlePowerUsage()
                                    + " bench="
                                    + node.getIdlePowerUsage());
                    h.assertTrue(menu.wired() && a != b, "independent wired network");
                    var chest = AEItemKey.of(Items.CHEST);
                    for (var part : bill.parts()) {
                        var key = AEItemKey.of(part.ingredient().getItems()[0]);
                        int n = key.equals(chest) ? 10 : part.count();
                        h.assertTrue(
                                a.insert(key, n, Actionable.MODULATE, source) == n, "fill local");
                    }
                    // Simulate another consumer taking the last ingredient after the quote.
                    var last = AEItemKey.of(bill.parts().getLast().ingredient().getItems()[0]);
                    var first = AEItemKey.of(bill.parts().getFirst().ingredient().getItems()[0]);
                    long before = a.extract(first, 10000, Actionable.SIMULATE, source);
                    var held =
                            WorksSupply.plan(
                                    player,
                                    level.getBlockEntity(bench),
                                    bill.parts(),
                                    new int[bill.parts().size()]);
                    long removed = a.extract(last, 10000, Actionable.MODULATE, source);
                    h.assertTrue(
                            removed > 0 && held != null && !held.consume(), "stale reservation");
                    h.assertTrue(
                            a.extract(first, 10000, Actionable.SIMULATE, source) == before,
                            "rollback earlier ingredients");
                    h.assertTrue(
                            a.insert(last, removed, Actionable.MODULATE, source) == removed,
                            "restore fixture");
                    long started = System.nanoTime();
                    for (int i = 0; i < 50; i++) {
                        menu.cost();
                    }
                    System.out.println("ME 50 quotes us " + (System.nanoTime() - started) / 1000);
                    b.insert(chest, 64, Actionable.MODULATE, source);
                    inv.setItem(2, new ItemStack(Items.CHEST, 3));
                    h.assertTrue(
                            !menu.clickMenuButton(player, Works.Menu.BUILD)
                                    && inv.countItem(Items.CHEST) == 3,
                            "short bill");
                    h.assertTrue(
                            a.extract(chest, 100, Actionable.SIMULATE, source) == 10,
                            "no premature extraction");
                    inv.setItem(1, terminal);
                    terminal.set(AE2wtlibComponents.PICK_BLOCK, false);
                    menu.clickMenuButton(player, Works.Menu.ME);
                    h.assertTrue(menu.status() == Works.Menu.Status.TERMINAL, "pick disabled");
                    terminal.set(AE2wtlibComponents.PICK_BLOCK, true);
                    menu.clickMenuButton(player, Works.Menu.ME);
                    h.assertTrue(
                            inv.getItem(2).getCount() == 22 && menu.cost().ready(),
                            "wireless deficit " + menu.status());
                    h.assertTrue(
                            a.extract(chest, 100, Actionable.SIMULATE, source) == 10,
                            "button left cable alone");
                    menu.clickMenuButton(player, Works.Menu.ME);
                    h.assertTrue(
                            b.extract(chest, 100, Actionable.SIMULATE, source) == 45,
                            "no double request");
                    inv.setItem(1, ItemStack.EMPTY);
                    h.assertTrue(
                            menu.clickMenuButton(player, Works.Menu.BUILD)
                                    && menu.getCarried().is(Stock.GOODS.item.get()),
                            "build without terminal");
                    h.assertTrue(
                            !menu.clickMenuButton(player, Works.Menu.BUILD)
                                    && menu.getCarried().getCount() == 1,
                            "repeated build cannot duplicate output");
                    h.assertTrue(
                            inv.countItem(Items.CHEST) == 0
                                    && a.extract(chest, 100, Actionable.SIMULATE, source) == 0,
                            "exact charge");
                    menu.getSlot(0).set(menu.getCarried());
                    menu.setCarried(ItemStack.EMPTY);
                    menu.clickMenuButton(player, 16 + DyeColor.RED.getId());
                    var dye = AEItemKey.of(Items.RED_DYE);
                    int paint = menu.cost().parts().getFirst().count();
                    a.insert(dye, paint, Actionable.MODULATE, source);
                    inv.setItem(2, new ItemStack(Items.RED_DYE, 2));
                    h.assertTrue(
                            menu.clickMenuButton(player, Works.Menu.BUILD)
                                    && inv.countItem(Items.RED_DYE) == 2
                                    && a.extract(dye, paint, Actionable.SIMULATE, source) == 0,
                            "wired repaint takes priority");
                    level.removeBlock(bench.east(2), false);
                    h.runAfterDelay(
                            5,
                            () -> {
                                h.assertTrue(
                                        !((Works.Display) level.getBlockEntity(bench.east()))
                                                .connected(Direction.EAST),
                                        "remove collar");
                                level.removeBlock(bench, false);
                                h.succeed();
                            });
                });
    }
}
