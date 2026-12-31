package dk.trains.wagon.infrastructure;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Path;

@GameTestHolder("tsutrains")
@PrefixGameTestTemplate(false)
public class CargoUpgrade {
    @GameTest(template = "empty")
    public static void upgrade(GameTestHelper h) throws Exception {
        var path = Path.of(System.getProperty("qa.snapshot"));
        var lookup = h.getLevel().registryAccess();
        var p = BlockPos.ZERO;
        var goods =
                new Goods.Store(p, Trains.HOLD.get().defaultBlockState().setValue(Bin.COUNT, 4));
        var bulk = new Bin.Store(p, Trains.BIN.get().defaultBlockState().setValue(Bin.COUNT, 2));
        var cell =
                new Battery.Store(
                        p, Trains.CELL.get().defaultBlockState().setValue(Battery.COUNT, 4));
        var tank =
                new Vessel.Tank(
                        p, Trains.VESSEL.get().defaultBlockState().setValue(Vessel.COUNT, 4));
        if (Boolean.getBoolean("qa.writeLegacy")) {
            for (int i = 0; i < 216; i++) {
                goods.load.setStackInSlot(i, new ItemStack(Items.DIAMOND, 3));
            }
            bulk.load.setStackInSlot(0, new ItemStack(Items.STONE, 51200));
            cell.set(25600000);
            tank.getTankInventory().setFluid(new FluidStack(Fluids.WATER, 256000));
            var tag = new CompoundTag();
            tag.put("goods", goods.saveWithoutMetadata(lookup));
            tag.put("bulk", bulk.saveWithoutMetadata(lookup));
            tag.put("cell", cell.saveWithoutMetadata(lookup));
            tag.put("tank", tank.saveWithoutMetadata(lookup));
            NbtIo.write(tag, path);
            System.out.println("MIGRATION wrote legacy data");
        } else {
            var tag = NbtIo.read(path);
            goods.loadWithComponents(tag.getCompound("goods"), lookup);
            bulk.loadWithComponents(tag.getCompound("bulk"), lookup);
            cell.loadWithComponents(tag.getCompound("cell"), lookup);
            tank.loadWithComponents(tag.getCompound("tank"), lookup);
            for (int i = 0; i < 216; i++) {
                h.assertTrue(
                        goods.load.getStackInSlot(i).is(Items.DIAMOND)
                                && goods.load.getStackInSlot(i).getCount() == 3,
                        "stack " + i);
            }
            h.assertTrue(
                    !goods.load.insertItem(0, new ItemStack(Items.DIAMOND), false).isEmpty(),
                    "overload");
            h.assertTrue(
                    bulk.load.getStackInSlot(0).getCount() == 51200
                            && cell.storedEnergy() == 25600000
                            && tank.getTankInventory().getFluidAmount() == 256000,
                    "cargo amounts");
            System.out.println("MIGRATION restored all four cargo types");
        }
        h.succeed();
    }
}
