package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.contraptions.minecart.TrainCargoManager;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

@GameTestHolder("tsutrains")
@PrefixGameTestTemplate(false)
public class TransitTests {
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void cargoAcrossLevels(GameTestHelper h) {
        var source = h.getLevel();
        var target = source.getServer().getLevel(Level.NETHER);
        h.assertTrue(target != null, "missing Nether");
        var manager = new TrainCargoManager();
        var zero = BlockPos.ZERO;
        var goods =
                new Goods.Store(zero, Trains.HOLD.get().defaultBlockState().setValue(Bin.COUNT, 4));
        var bulk =
                new Bin.Store(
                        zero.east(), Trains.BIN.get().defaultBlockState().setValue(Bin.COUNT, 4));
        var cell =
                new Battery.Store(
                        zero.east(2),
                        Trains.CELL.get().defaultBlockState().setValue(Battery.COUNT, 4));
        var tank =
                new Vessel.Tank(
                        zero.east(3),
                        Trains.VESSEL.get().defaultBlockState().setValue(Vessel.COUNT, 4));
        goods.load.setStackInSlot(0, new ItemStack(Items.DIAMOND, 37));
        bulk.load.setStackInSlot(0, new ItemStack(Items.STONE, 3));
        cell.set(1);
        tank.getTankInventory().setFluid(new FluidStack(Fluids.WATER, 1));
        for (var be : List.of(goods, bulk, cell, tank)) {
            be.setLevel(source);
            manager.addBlock(source, be.getBlockState(), be.getBlockPos(), be.getBlockPos(), be);
        }
        manager.initialize();
        var saved = new CompoundTag();
        manager.write(saved, source.registryAccess(), false);
        var restored = new TrainCargoManager();
        restored.read(saved, target.registryAccess(), false, null);
        var items = restored.getAllItemStorages();
        h.assertTrue(
                items.get(zero).getStackInSlot(0).getCount() == 37
                        && items.get(zero.east()).getStackInSlot(0).getCount() == 3
                        && ((Battery.Load) items.get(zero.east(2))).getEnergyStored() == 1
                        && restored.getFluids().getFluidInTank(0).getAmount() == 1,
                "cargo after dimension transfer");
        // A remote chunk receives a short-lived access ticket only. No player or forced load.
        var pos = new BlockPos(30408, 180, 30408);
        h.assertTrue(target.isEmptyBlock(pos), "occupied test position");
        target.setBlockAndUpdate(pos, goods.getBlockState());
        var before = (Goods.Store) target.getBlockEntity(pos);
        items.get(zero).unmount(target, goods.getBlockState(), pos, before);
        h.succeedWhen(
                () -> {
                    h.assertTrue(!target.hasChunkAt(pos), "waiting for chunk unload");
                    target.getChunkAt(pos);
                    var after = (Goods.Store) target.getBlockEntity(pos);
                    h.assertTrue(
                            after != before
                                    && after.load.getStackInSlot(0).is(Items.DIAMOND)
                                    && after.load.getStackInSlot(0).getCount() == 37,
                            "unloaded cargo");
                    target.removeBlock(pos, false);
                });
    }
}
