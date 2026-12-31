package dk.trains.wagon.infrastructure;

import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE;

import com.simibubi.create.Create;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;

final class Restart extends Loop06 {
    static void save(int n) {
        if (n == 120) {
            cargo(true);
        }
        if (n == 216) {
            if (train.derailed || Math.abs(train.speed) < .01) {
                throw new IllegalStateException("train stopped");
            }
            cargo(false);
            System.out.println("RESTART saving in motion speed=" + train.speed);
            BerPhoto.finished = true;
        }
    }

    static void check(int n) {
        if (n < 100) {
            return;
        }
        train =
                Create.RAILWAYS.trains.values().stream()
                        .filter(t -> t.carriages.size() == 3)
                        .findFirst()
                        .orElseThrow();
        cargo(false);
        System.out.println("RESTART restored loaded train");
        BerPhoto.finished = true;
    }

    private static void cargo(boolean fill) {
        int found = 0;
        for (var car : train.carriages) {
            var entity = car.anyAvailableEntity();
            if (entity == null) {
                continue;
            }
            var manager = entity.getContraption().getStorage();
            for (var item : manager.getAllItemStorages().values()) {
                if (item instanceof Goods.Load goods) {
                    if (fill) {
                        goods.insertItem(0, new ItemStack(Items.DIAMOND, 37), false);
                    }
                    if (!goods.getStackInSlot(0).is(Items.DIAMOND)
                            || goods.getStackInSlot(0).getCount() != 37) {
                        throw new IllegalStateException("goods");
                    }
                } else if (item instanceof Bin.Load bin) {
                    if (fill) {
                        bin.insertItem(0, new ItemStack(Items.STONE, 53), false);
                    }
                    if (bin.getStackInSlot(0).getCount() != 53) {
                        throw new IllegalStateException("bulk");
                    }
                } else if (item instanceof Battery.Load cell) {
                    if (fill) {
                        cell.receiveEnergy(321, false);
                    }
                    if (cell.getEnergyStored() != 321) {
                        throw new IllegalStateException("energy");
                    }
                } else {
                    continue;
                }
                found++;
            }
            for (var tank : manager.getFluids().storages.values()) {
                if (fill) {
                    tank.fill(new FluidStack(Fluids.WATER, 12345), EXECUTE);
                }
                if (tank.getFluidInTank(0).getAmount() != 12345) {
                    throw new IllegalStateException("water");
                }
                found++;
            }
        }
        if (found != 4) {
            throw new IllegalStateException("cargo sections " + found);
        }
    }
}
