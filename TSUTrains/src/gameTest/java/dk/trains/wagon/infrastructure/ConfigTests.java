package dk.trains.wagon.infrastructure;

import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.List;

@GameTestHolder("tsutrains")
@PrefixGameTestTemplate(false)
public class ConfigTests {
    @GameTest(template = "empty")
    public static void installedCapacity(GameTestHelper h) {
        var lookup = h.getLevel().registryAccess();
        h.assertTrue(TrainConfig.debugLogging() == Boolean.getBoolean("qa.customConfig"), "debug logging");
        if (Boolean.getBoolean("qa.customConfig")) {
            h.assertTrue(
                    TrainConfig.fluid() == 2048000
                            && TrainConfig.bulk() == 131072
                            && TrainConfig.energy() == 200000000
                            && TrainConfig.slots() == 640
                            && TrainConfig.paintMicros() == 2000000
                            && TrainConfig.refresh() == 5
                            && TrainConfig.reachSquared() == 144
                            && TrainConfig.transfer(9999) == 4096,
                    "custom TOML");
        }
        System.out.println(
                "CONFIG "
                        + TrainConfig.fluid()
                        + " mB "
                        + TrainConfig.bulk()
                        + " items "
                        + TrainConfig.slots()
                        + " slots "
                        + TrainConfig.energy()
                        + " FE");
        var pos = BlockPos.ZERO;
        var tank =
                new Vessel.Tank(
                        pos, Trains.VESSEL.get().defaultBlockState().setValue(Vessel.COUNT, 4));
        int mb = tank.getTankInventory().getCapacity();
        h.assertTrue(mb == TrainConfig.fluid() / 4, "new tank");
        var inventory = tank.getTankInventory();
        inventory.setFluid(new FluidStack(Fluids.WATER, mb + 1000));
        var saved = tank.saveWithoutMetadata(lookup);
        saved.putInt("InstalledMb", mb + 1000);
        inventory.setFluid(FluidStack.EMPTY);
        tank.loadWithComponents(saved, lookup);
        var water = new FluidStack(Fluids.WATER, 100);
        h.assertTrue(
                inventory.getCapacity() == mb
                        && inventory.getFluidAmount() == mb + 1000
                        && inventory.fill(water, EXECUTE) == 0,
                "tank overflow");
        inventory.drain(1003, EXECUTE);
        h.assertTrue(inventory.fill(water, EXECUTE) == 3, "tank resumes");
        var bulk = new Bin.Store(pos, Trains.BIN.get().defaultBlockState().setValue(Bin.COUNT, 2));
        saved = bulk.saveWithoutMetadata(lookup);
        saved.putInt("InstalledItems", 400000);
        saved.put("Sample", new ItemStack(Items.STONE).save(lookup));
        saved.putInt("Amount", 300000);
        bulk.loadWithComponents(saved, lookup);
        h.assertTrue(
                bulk.load.limit == TrainConfig.bulk() / 2
                        && bulk.load.getStackInSlot(0).getCount() == 300000,
                "no lost items");
        var stone = new ItemStack(Items.STONE, 64);
        h.assertTrue(bulk.load.insertItem(0, stone, false).getCount() == 64, "overloaded bin");
        while (bulk.load.getStackInSlot(0).getCount() > bulk.load.limit) {
            bulk.load.extractItem(
                    0,
                    Math.min(64, bulk.load.getStackInSlot(0).getCount() - bulk.load.limit),
                    false);
        }
        bulk.load.extractItem(0, 3, false);
        h.assertTrue(bulk.load.insertItem(0, stone, false).getCount() == 61, "bulk resumes");
        var battery =
                new Battery.Store(
                        pos, Trains.CELL.get().defaultBlockState().setValue(Battery.COUNT, 4));
        saved = battery.saveWithoutMetadata(lookup);
        saved.putInt("InstalledFE", 300000000);
        saved.putInt("Energy", 250000000);
        battery.loadWithComponents(saved, lookup);
        h.assertTrue(
                battery.capacity() == TrainConfig.energy() / 4
                        && battery.storedEnergy() == 250000000,
                "no lost energy");
        var cell = new Battery.Load(battery.capacity(), battery.storedEnergy());
        h.assertTrue(
                cell.receiveEnergy(100, false) == 0
                        && cell.extractEnergy(100, false) == 100
                        && cell.getEnergyStored() == 249999900,
                "battery overflow");
        cell = new Battery.Load(battery.capacity(), battery.capacity() + 10);
        h.assertTrue(
                cell.extractEnergy(13, false) == 13 && cell.receiveEnergy(100, false) == 3,
                "battery resumes");
        saved.remove("InstalledFE");
        saved.putInt("Energy", 123);
        battery.loadWithComponents(saved, lookup);
        h.assertTrue(
                battery.capacity() == TrainConfig.energy() / 4 && battery.storedEnergy() == 123,
                "legacy battery");
        var goods =
                new Goods.Store(pos, Trains.HOLD.get().defaultBlockState().setValue(Bin.COUNT, 4));
        int limit = TrainConfig.slots() / 4;
        var old = new ItemStackHandler(limit + 2);
        for (int i = 0; i < limit + 2; i++) {
            old.setStackInSlot(i, new ItemStack(Items.DIAMOND));
        }
        saved = goods.saveWithoutMetadata(lookup);
        saved.put("Cargo", old.serializeNBT(lookup));
        goods.loadWithComponents(saved, lookup);
        var hold = goods.load;
        h.assertTrue(
                hold.limit == limit && hold.getStackInSlot(limit + 1).is(Items.DIAMOND),
                "last slot preserved");
        var gem = new ItemStack(Items.DIAMOND);
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        var other = new Goods.Load(limit, List.of(), 8);
        var menu =
                new GoodsMenu(
                        1,
                        player.getInventory(),
                        new Goods.Load[] {other, hold, other, other},
                        1,
                        p -> true);
        player.getInventory().setItem(9, gem.copy());
        h.assertTrue(
                menu.quickMoveStack(player, menu.totalSlots()).isEmpty()
                        && hold.getStackInSlot(0).getCount() == 1,
                "blocked shift-click");
        h.assertTrue(
                !menu.quickMoveStack(player, menu.sectionSize()).isEmpty(), "withdraw over limit");
        h.assertTrue(
                !hold.insertItem(0, gem, false).isEmpty()
                        && !hold.insertItem(1, gem, false).isEmpty(),
                "goods overflow");
        hold.extractItem(limit + 1, 1, false);
        h.assertTrue(
                hold.insertItem(limit, gem, false).isEmpty()
                        && hold.getStackInSlot(limit).getCount() == 2
                        && !hold.insertItem(0, gem, false).isEmpty(),
                "full section with gap and partial tail");
        hold.extractItem(limit, 2, false);
        h.assertTrue(
                hold.insertItem(0, gem, false).isEmpty()
                        && !hold.insertItem(limit, gem, false).isEmpty(),
                "goods resumes");
        old.setSize(1);
        old.setStackInSlot(0, gem);
        saved.put("Cargo", old.serializeNBT(lookup));
        goods.loadWithComponents(saved, lookup);
        h.assertTrue(
                hold.getSlots() == limit && hold.insertItem(limit - 1, gem, false).isEmpty(),
                "goods expansion");
        hold.markClean();
        hold.extractItem(limit - 1, 1, false);
        h.assertTrue(!hold.isDirty(), "same display group does not need a model update");
        hold.extractItem(0, 1, false);
        h.assertTrue(hold.isDirty(), "empty model requires sync");
        h.succeed();
    }
}
