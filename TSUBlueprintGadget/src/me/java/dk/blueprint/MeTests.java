package dk.blueprint;

import appeng.api.config.Actionable;
import appeng.api.features.GridLinkables;
import appeng.api.implementations.items.IAEItemPowerStorage;
import appeng.api.networking.security.IActionSource;
import appeng.api.orientation.BlockOrientation;
import appeng.api.orientation.RelativeSide;
import appeng.api.stacks.AEItemKey;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import de.mari_023.ae2wtlib.api.AE2wtlibComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.*;
import java.util.ArrayList;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class MeTests {
    @GameTest(template = "empty", batch = "wirelessWater", timeoutTicks = 900)
    public static void channelFromMe(GameTestHelper h) {
        channel(h, false);
    }

    @GameTest(template = "empty", batch = "terminalWater", timeoutTicks = 900)
    public static void channelFromTerminal(GameTestHelper h) {
        channel(h, true);
    }

    private static void channel(GameTestHelper h, boolean wireless) {
        var p = BlueprintTests.survival(h, "MeWater");
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(10, 14, 10));
        var ap = AEBlocks.WIRELESS_ACCESS_POINT.block().defaultBlockState();
        var back = BlockOrientation.get(ap).getSide(RelativeSide.BACK);
        var drivePos = back.getAxis().isVertical() ? pos.east() : pos.above();
        var access = pos.relative(back.getOpposite());
        level.setBlockAndUpdate(drivePos, AEBlocks.DRIVE.block().defaultBlockState());
        level.setBlockAndUpdate(pos, AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        level.setBlockAndUpdate(access, ap);
        var drive = (DriveBlockEntity) level.getBlockEntity(drivePos);
        drive.getInternalInventory().setItemDirect(0, AEItems.FLUID_CELL_64K.stack());
        h.runAfterDelay(80, () -> {
            try {
                ChannelTests.exercise(h, p, tool -> {
                    var store = drive.getMainNode().getGrid().getStorageService().getInventory();
                    var water = appeng.api.stacks.AEFluidKey.of(net.minecraft.world.level.material.Fluids.WATER);
                    var source = IActionSource.ofPlayer(p);
                    long initial = store.insert(water, 1000000, Actionable.MODULATE, source);
                    h.assertTrue(initial == 1000000, "fluid cell");
                    if (wireless) {
                        var terminal = AEItems.WIRELESS_CRAFTING_TERMINAL.stack();
                        GridLinkables.get(terminal.getItem()).link(terminal, GlobalPos.of(level.dimension(), access));
                        ((IAEItemPowerStorage) terminal.getItem()).injectAEPower(terminal, 50000, Actionable.MODULATE);
                        terminal.set(AE2wtlibComponents.PICK_BLOCK, true);
                        p.getInventory().setItem(1, terminal);
                        h.assertTrue(GadgetNBT.getBoundPos(tool) == null, "unexpected binding");
                        var fluid = new net.neoforged.neoforge.fluids.FluidStack(net.minecraft.world.level.material.Fluids.WATER, 1000);
                        var handler = de.mari_023.ae2wtlib.wct.CraftingTerminalHandler.getCraftingTerminalHandler(p);
                        h.assertTrue(handler.inRange(), "wireless range");
                        h.assertTrue(!MeSupply.water(p, tool, fluid, false), "auto request disabled");
                        var storage = new GadgetStorage(tool, BG2Data.get(p.server.overworld()));
                        storage.setAutoMe(true);
                        terminal.set(AE2wtlibComponents.PICK_BLOCK, false);
                        h.assertTrue(!MeSupply.water(p, tool, fluid, false), "pick disabled");
                        terminal.set(AE2wtlibComponents.PICK_BLOCK, true);
                        h.assertTrue(MeSupply.water(p, tool, fluid, true), "terminal simulation");
                        h.assertTrue(store.extract(water, initial, Actionable.SIMULATE, source) == initial, "simulation consumed water");
                        storage.setAutoMe(false);
                    } else {
                        var hit = new net.minecraft.world.phys.BlockHitResult(access.getCenter(), back.getOpposite(), access, false);
                        h.assertTrue(((Blueprint.Gadget) tool.getItem()).bindToInventory(level, p, tool, hit), "bind AP");
                    }
                    return () -> {
                        long used = initial - store.extract(water, initial, Actionable.SIMULATE, source);
                        System.out.println("ME fluid channel used " + used + " mB");
                        // 341 sources remain after placing the guide in the original river.
                        h.assertTrue(used == (wireless ? 656 : 656 - 341) * 1000L, "ME fluid consumption");
                    };
                }, wireless);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void checkOverflow(GameTestHelper h, net.minecraft.server.level.ServerPlayer p,
            ItemStack tool, Library library, CompoundTag req, DriveBlockEntity drive, BlockPos pos) {
        var world = h.getLevel();
        var chestPos = pos.south(2);
        world.setBlockAndUpdate(chestPos, Blocks.BARREL.defaultBlockState());
        var barrel = (net.minecraft.world.Container) world.getBlockEntity(chestPos);
        barrel.setItem(0, new ItemStack(Items.STONE, 30));
        GadgetNBT.setBoundPos(tool, GlobalPos.of(world.dimension(), chestPos));
        boolean equipped = net.neoforged.fml.ModList.get().isLoaded("sophisticatedbackpacks");
        if (equipped) {
            var bag = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("sophisticatedbackpacks:backpack")));
            // Новый рюкзак до первого открытия выдаёт пустой обработчик NeoForge.
            try {
                var wrapper = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper");
                var instance = wrapper.getMethod("fromStack", ItemStack.class).invoke(null, bag);
                wrapper.getMethod("getInventoryHandler").invoke(instance);
            } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
            var curios = top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p).orElseThrow();
            curios.setEquippedCurio("back", 0, bag);
            var slots = curios.findCurio("back", 0).orElseThrow().stack()
                    .getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.ITEM);
            h.assertTrue(slots.insertItem(0, new ItemStack(Items.STONE, 5), false).isEmpty(), "bag setup");
        }
        h.runAfterDelay(5, () -> {
            try {
                var response = new CompoundTag();
                library.apply(p, req, response, "me");
                h.assertTrue(response.getInt("meDelivered") == (equipped ? 49 : 54)
                        && response.getInt("meDelivered") == response.getInt("meRequested"), "overflow receipt");
                h.assertTrue(response.getCompound("stock").getInt("minecraft:stone") == 148,
                        "overflow stock " + response);
                h.assertTrue(barrel.getItem(0).getCount() == (equipped ? 30 : 64), "overflow priority");
                var storage = drive.getMainNode().getGrid().getStorageService().getInventory();
                long balance = storage.extract(AEItemKey.of(Items.STONE), 200, Actionable.SIMULATE, IActionSource.ofPlayer(p));
                h.assertTrue(balance == (equipped ? 13 : 8), "ME balance " + balance);
                System.out.println("ME overflow PASSED backpack=" + equipped);
                checkAutoPaste(h, p, tool, library, drive, pos.south(4));
            } catch (java.io.IOException e) { throw new RuntimeException(e); }
        });
    }

    private static void checkAutoPaste(GameTestHelper h, net.minecraft.server.level.ServerPlayer p,
            ItemStack tool, Library library, DriveBlockEntity drive, BlockPos target) throws java.io.IOException {
        var storage = drive.getMainNode().getGrid().getStorageService().getInventory();
        var gold = AEItemKey.of(Items.GOLD_BLOCK);
        var source = IActionSource.ofPlayer(p);
        storage.insert(gold, 10, Actionable.MODULATE, source);
        var cells = new ArrayList<StatePos>();
        for (int i = 0; i < 4; i++)
            cells.add(new StatePos(Blocks.GOLD_BLOCK.defaultBlockState(), BlockPos.ZERO.east(i)));
        var row = Catalog.get(p.server, GadgetNBT.getUUID(tool)).create("", "Auto", false);
        new GadgetStorage(tool, BG2Data.get(p.server.overworld())).activate(row, cells);
        tool.getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.ITEM)
                .receiveEnergy(10000, false);
        h.assertTrue(!GadgetStorage.autoMe(tool), "auto-fetch must be opt-in");
        var result = new CompoundTag();
        h.assertTrue(library.apply(p, new CompoundTag(), result, "autoMe") && result.getBoolean("autoMe")
                && GadgetStorage.autoMe(tool.copy()), "auto-fetch not saved");
        p.getInventory().setItem(6, new ItemStack(Items.GOLD_BLOCK));
        h.getLevel().setBlockAndUpdate(target, Blocks.GOLD_BLOCK.defaultBlockState());
        GadgetNBT.setAnchorPos(tool, target.below());
        tool.use(h.getLevel(), p, InteractionHand.MAIN_HAND);
        h.assertTrue(storage.extract(gold, 10, Actionable.SIMULATE, source) == 8, "wrong auto-fetch deficit");
        h.runAfterDelay(85, () -> {
            for (int i = 0; i < 4; i++)
                h.assertTrue(h.getLevel().getBlockState(target.east(i)).is(Blocks.GOLD_BLOCK), "incomplete paste");
            h.assertTrue(p.getInventory().countItem(Items.GOLD_BLOCK) == 0, "unused gold");
            GadgetNBT.setAnchorPos(tool, target.below());
            tool.use(h.getLevel(), p, InteractionHand.MAIN_HAND);
            h.assertTrue(storage.extract(gold, 10, Actionable.SIMULATE, source) == 8, "duplicate fetch");
            System.out.println("ME auto paste PASSED");
            largePaste(h, p, tool, drive, target.above(8));
        });
    }

    private static void largePaste(GameTestHelper h, net.minecraft.server.level.ServerPlayer p,
            ItemStack tool, DriveBlockEntity drive, BlockPos target) {
        var storage = drive.getMainNode().getGrid().getStorageService().getInventory();
        var key = AEItemKey.of(Items.GOLD_BLOCK);
        var source = IActionSource.ofPlayer(p);
        storage.insert(key, 150, Actionable.MODULATE, source);
        var cells = new ArrayList<StatePos>();
        for (int i = 0; i < 16384; i++)
            cells.add(new StatePos((i < 130 ? Blocks.GOLD_BLOCK : Blocks.AIR).defaultBlockState(),
                    new BlockPos(i % 16, i / 256, i / 16 % 16)));
        var row = new CompoundTag();
        row.putString("id", java.util.UUID.randomUUID().toString());
        row.putString("name", "Batch");
        new GadgetStorage(tool, BG2Data.get(p.server.overworld())).activate(row, cells);
        var power = tool.getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.ITEM);
        power.receiveEnergy(10000, false);
        int start = power.getEnergyStored();
        GadgetNBT.setAnchorPos(tool, target.below());
        tool.use(h.getLevel(), p, InteractionHand.MAIN_HAND);
        h.assertTrue(LargePaste.cancel(p, tool) && power.getEnergyStored() == start, "cancel before FE debit");
        GadgetNBT.setAnchorPos(tool, target.below());
        tool.use(h.getLevel(), p, InteractionHand.MAIN_HAND);
        h.assertTrue(storage.extract(key, 200, Actionable.SIMULATE, source) == 158, "premature withdrawal");
        h.runAfterDelay(220, () -> {
            for (int i = 0; i < 130; i++)
                h.assertTrue(h.getLevel().getBlockState(target.offset(cells.get(i).pos)).is(Blocks.GOLD_BLOCK),
                        "missing batch block " + i);
            h.assertTrue(storage.extract(key, 200, Actionable.SIMULATE, source) == 28, "batch balance");
            h.assertTrue(p.getInventory().countItem(Items.GOLD_BLOCK) == 0, "unused batch");
            h.assertTrue(start - power.getEnergyStored() == 130 *
                    com.direwolf20.buildinggadgets2.util.BuildingUtils.getEnergyCost(tool), "batch FE");
            if (!Boolean.getBoolean("blueprint.stability")) {
                h.succeed();
                return;
            }
            var next = target.above(3);
            storage.insert(key, 150, Actionable.MODULATE, source);
            power.receiveEnergy(20000, false);
            int before = power.getEnergyStored();
            GadgetNBT.setAnchorPos(tool, next.below());
            tool.use(h.getLevel(), p, InteractionHand.MAIN_HAND);
            h.runAfterDelay(1, new Runnable() {
                int ticks;

                @Override public void run() {
                    long left = storage.extract(key, 200, Actionable.SIMULATE, source);
                    if (left == 178) {
                        h.assertTrue(++ticks < 100, "no first ME refill");
                        h.runAfterDelay(1, () -> run());
                        return;
                    }
                    h.assertTrue(left == 114, "first batch must be exactly 64");
                    // The player takes the wireless terminal out of the hotbar and inventory.
                    var terminal = p.getInventory().removeItemNoUpdate(1);
                    h.runAfterDelay(200, () -> {
                        int placed = 0;
                        for (int i = 0; i < 130; i++)
                            if (h.getLevel().getBlockState(next.offset(cells.get(i).pos)).is(Blocks.GOLD_BLOCK)) placed++;
                        long balance = storage.extract(key, 200, Actionable.SIMULATE, source);
                        System.out.println("STABILITY offline placed=" + placed + " ME=" + (178 - balance)
                                + " FE=" + (before - power.getEnergyStored()));
                        h.assertTrue(balance == 114 && placed == 64 && p.getInventory().countItem(Items.GOLD_BLOCK) == 0,
                                "continued ME withdrawal or loss after terminal removal");
                        int fee = com.direwolf20.buildinggadgets2.util.BuildingUtils.getEnergyCost(tool);
                        h.assertTrue(before - power.getEnergyStored() == placed * fee, "FE charged while offline");
                        p.getInventory().setItem(1, terminal);
                        GadgetNBT.setAnchorPos(tool, next.below());
                        tool.use(h.getLevel(), p, InteractionHand.MAIN_HAND);
                        h.runAfterDelay(210, () -> {
                            for (int i = 0; i < 130; i++)
                                h.assertTrue(h.getLevel().getBlockState(next.offset(cells.get(i).pos)).is(Blocks.GOLD_BLOCK),
                                        "incomplete retry after reconnect " + i);
                            long remaining = storage.extract(key, 200, Actionable.SIMULATE, source);
                            System.out.println("STABILITY reconnect placed=130 ME=" + (178 - remaining)
                                    + " FE=" + (before - power.getEnergyStored()));
                            h.assertTrue(remaining == 48 && p.getInventory().countItem(Items.GOLD_BLOCK) == 0,
                                    "duplicate ME debit after reconnect");
                            int expected = 130 * fee;
                            h.assertTrue(before - power.getEnergyStored() == expected, "extra FE after reconnect "
                                    + (before - power.getEnergyStored() - expected));
                            h.succeed();
                        });
                    });
                }
            });
        });
    }

    @GameTest(template = "empty", batch = "wirelessShapes", timeoutTicks = 400)
    public static void shapeSupply(GameTestHelper h) throws Exception {
        wireless(h, true);
    }

    @GameTest(template = "empty", batch = "wireless", timeoutTicks = 1200)
    public static void request(GameTestHelper h) throws Exception {
        wireless(h, false);
    }

    private static void wireless(GameTestHelper h, boolean shapes) throws Exception {
        var p = BlueprintTests.survival(h, shapes ? "MeShapes" : "MeTester");
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(3, 10, 3));
        p.setPos(pos.getCenter().add(2, 1, 0));
        var ap = AEBlocks.WIRELESS_ACCESS_POINT.block().defaultBlockState();
        var back = BlockOrientation.get(ap).getSide(RelativeSide.BACK);
        var drivePos = back.getAxis().isVertical() ? pos.east() : pos.above();
        level.setBlockAndUpdate(drivePos, AEBlocks.DRIVE.block().defaultBlockState());
        level.setBlockAndUpdate(pos, AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
        level.setBlockAndUpdate(pos.relative(back.getOpposite()), ap);
        var drive = (DriveBlockEntity) level.getBlockEntity(drivePos);
        drive.getInternalInventory().setItemDirect(0, AEItems.ITEM_CELL_1K.stack());
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var terminal = AEItems.WIRELESS_CRAFTING_TERMINAL.stack();
        GridLinkables.get(terminal.getItem()).link(terminal, GlobalPos.of(level.dimension(), pos.relative(back.getOpposite())));
        ((IAEItemPowerStorage) terminal.getItem()).injectAEPower(terminal, 50000, Actionable.MODULATE);
        if (shapes) {
            GadgetNBT.getUUID(tool);
            tool.getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.ITEM).receiveEnergy(10000, false);
            p.getInventory().setItem(1, terminal);
            terminal.set(AE2wtlibComponents.PICK_BLOCK, true);
            var target = pos.south(4);
            level.setBlockAndUpdate(target, Blocks.STONE.defaultBlockState());
            p.setXRot(90);
            p.setPos(target.above(3).getBottomCenter());
            p.setOldPosAndRot();
            GadgetNBT.setMode(tool, Construction.lastShape(tool));
            GadgetNBT.setToolRange(tool, 1);
            GadgetNBT.setGadgetBlockState(tool, Blocks.GOLD_BLOCK.defaultBlockState());
            var toggle = new CompoundTag();
            toggle.putString("op", "toggleModeMe");
            h.runAfterDelay(100, () -> {
                var store = drive.getMainNode().getGrid().getStorageService().getInventory();
                var gold = AEItemKey.of(Items.GOLD_BLOCK);
                var iron = AEItemKey.of(Items.IRON_BLOCK);
                var source = IActionSource.ofPlayer(p);
                store.insert(gold, 10, Actionable.MODULATE, source);
                store.insert(iron, 10, Actionable.MODULATE, source);
                tool.use(level, p, InteractionHand.MAIN_HAND);
                h.assertTrue(store.extract(gold, 10, Actionable.SIMULATE, source) == 10, "ME disabled");
                Library.handle(p, toggle);
                h.assertTrue(GadgetStorage.autoMe(tool) && !Library.active(tool), "toggle without blueprint");
                tool.use(level, p, InteractionHand.MAIN_HAND);
                h.runAfterDelay(75, () -> {
                    h.assertTrue(level.getBlockState(target.above()).is(Blocks.GOLD_BLOCK), "build from ME");
                    h.assertTrue(store.extract(gold, 10, Actionable.SIMULATE, source) == 9, "build deficit");
                    GadgetNBT.setMode(tool, Construction.lastShape(tool, true));
                    GadgetNBT.setGadgetBlockState(tool, Blocks.IRON_BLOCK.defaultBlockState());
                    tool.use(level, p, InteractionHand.MAIN_HAND);
                    h.runAfterDelay(75, () -> {
                        h.assertTrue(level.getBlockState(target.above()).is(Blocks.IRON_BLOCK), "exchange from ME");
                        tool.use(level, p, InteractionHand.MAIN_HAND);
                        h.assertTrue(store.extract(iron, 10, Actionable.SIMULATE, source) == 9, "repeat exchange");
                        Library.handle(p, toggle);
                        h.assertTrue(!GadgetStorage.autoMe(tool), "exchange toggle");
                        p.getInventory().setItem(4, new ItemStack(Items.GOLD_BLOCK));
                        Library.handle(p, toggle);
                        GadgetNBT.setGadgetBlockState(tool, Blocks.GOLD_BLOCK.defaultBlockState());
                        tool.use(level, p, InteractionHand.MAIN_HAND);
                        h.assertTrue(store.extract(gold, 10, Actionable.SIMULATE, source) == 9, "inventory first");
                        h.succeed();
                    });
                });
            });
            return;
        }
        var library = new Library(p, tool, 2);
        var catalog = Catalog.get(p.server, GadgetNBT.getUUID(tool));
        var row = catalog.create("", "ME", false);
        var cells = new ArrayList<StatePos>();
        for (var point : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(14, 0, 9)))
            cells.add(new StatePos(Blocks.STONE.defaultBlockState(), point.immutable()));
        for (int x = 0; x < 15; x++) {
            var block = x < 6 ? Blocks.OAK_PLANKS : x < 11 ? Blocks.GLASS : Blocks.SAND;
            cells.add(new StatePos(block.defaultBlockState(), new BlockPos(x, 0, 10)));
        }
        catalog.store(row, BG2Data.statePosListToNBTMapArray(cells));
        catalog.rows.put(row.getString("id"), row);
        var req = new CompoundTag();
        req.putString("id", row.getString("id"));
        var out = new CompoundTag();
        library.apply(p, req, out, "preview");
        h.assertTrue(!out.contains("meView"), "ME visible without terminal");
        p.getInventory().setItem(1, terminal);
        terminal.set(AE2wtlibComponents.PICK_BLOCK, false);
        library.apply(p, req, out, "preview");
        h.assertTrue(!out.contains("meView"), "ME visible with pick disabled");
        terminal.set(AE2wtlibComponents.PICK_BLOCK, true);
        p.getInventory().setItem(2, new ItemStack(Items.STONE, 12));
        h.runAfterDelay(100, () -> {
            try {
                var wireless = (appeng.blockentity.networking.WirelessAccessPointBlockEntity)
                        level.getBlockEntity(pos.relative(back.getOpposite()));
                var handler = de.mari_023.ae2wtlib.wct.CraftingTerminalHandler.getCraftingTerminalHandler(p);
                System.out.println("AP power=" + wireless.isPowered() + " grid=" + wireless.getGrid()
                        + " drive=" + drive.getMainNode().getGrid() + " terminal=" + handler.getTargetGrid()
                        + " inRange=" + handler.inRange() + " player=" + p.position());
                var store = drive.getMainNode().getGrid().getStorageService().getInventory();
                var stone = AEItemKey.of(Items.STONE);
                h.assertTrue(store.insert(stone, 200, Actionable.MODULATE, IActionSource.ofPlayer(p)) == 200,
                        "ME drive inactive");
                library.apply(p, req, out, "preview");
                h.assertTrue(out.contains("meView"), "terminal missing");
                req.putInt("meView", out.getInt("meView"));
                req.putString("resource", "minecraft:stone");
                req.putIntArray("removed", new int[]{0});
                req.putByteArray(AreaMask.AIR, new byte[]{2}); // x=1 is air, not a second stone order.
                var result = new CompoundTag();
                h.assertTrue(library.apply(p, req, result, "me"), "request failed");
                h.assertTrue(p.getInventory().countItem(Items.STONE) == 148, "wrong deficit " + result);
                h.assertTrue(store.extract(stone, 200, Actionable.SIMULATE, IActionSource.ofPlayer(p)) == 64,
                        "ME balance");
                h.assertTrue(p.getMainHandItem() == tool && p.getInventory().getItem(2).getCount() == 64,
                        "hotbar changed");
                System.out.println("ME pick PASSED " + result);
                h.runAfterDelay(5, () -> {
                    try {
                        for (int i = 3; i < p.getInventory().items.size(); i++)
                            p.getInventory().setItem(i, new ItemStack(Items.DIRT, 64));
                        p.getInventory().getItem(2).setCount(62);
                        var partial = new CompoundTag();
                        library.apply(p, req, partial, "me");
                        h.assertTrue(p.getInventory().countItem(Items.STONE) == 64
                                && partial.getString("notice").equals("mePartial"), "slot limit " + partial);
                        h.assertTrue(store.extract(stone, 200, Actionable.SIMULATE, IActionSource.ofPlayer(p)) == 62,
                                "overdraw");
                        var inv = p.getInventory();
                        inv.setItem(3, new ItemStack(Items.OAK_PLANKS, 2));
                        inv.setItem(4, new ItemStack(Items.GLASS, 1));
                        inv.setItem(5, new ItemStack(Items.SAND, 4));
                        var source = IActionSource.ofPlayer(p);
                        for (var item : java.util.List.of(Items.OAK_PLANKS, Items.GLASS, Items.SAND))
                            store.insert(AEItemKey.of(item), 32, Actionable.MODULATE, source);
                        req.putString("resource", MeSupply.ALL_MISSING);
                        req.put("excluded", MaterialFilter.encode(java.util.List.of("minecraft:glass")));
                        h.runAfterDelay(5, () -> {
                            try {
                                var batch = new CompoundTag();
                                library.apply(p, req, batch, "me");
                                h.assertTrue(batch.getString("notice").equals("mePartial"), "batch " + batch);
                                h.assertTrue(batch.getInt("meRequested") == 88 && batch.getInt("meDelivered") == 4
                                        && batch.getString("meReason").equals("meFull"), "receipt " + batch);
                                h.assertTrue(inv.countItem(Items.OAK_PLANKS) == 6 && inv.countItem(Items.GLASS) == 1
                                        && inv.countItem(Items.SAND) == 4, "filtered or stocked items overdrawn");
                                h.assertTrue(store.extract(AEItemKey.of(Items.OAK_PLANKS), 32,
                                        Actionable.SIMULATE, source) == 28, "wrong plank deficit");
                                h.assertTrue(inv.countItem(Items.STONE) == 64, "full inventory");
                                checkOverflow(h, p, tool, library, req, drive, pos);
                            } catch (java.io.IOException e) { throw new RuntimeException(e); }
                        });
                    } catch (java.io.IOException e) { throw new RuntimeException(e); }
                });
            } catch (java.io.IOException e) { throw new RuntimeException(e); }
        });
    }
}
