package dk.trains.wagon.infrastructure;

import com.google.common.collect.ImmutableMap;
import com.simibubi.create.api.contraption.storage.fluid.MountedFluidStorageWrapper;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.MountedStorageManager;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.minecart.TrainCargoManager;

import dk.trains.wagon.infrastructure.mixin.CargoChange;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.wrapper.CombinedInvWrapper;

public final class CargoRoute {
    // Create saves carriage storage separately from its blocks. Rebind old limits once
    // both are present, using the actual section layout even for pre-config trains.
    public static void refresh(Contraption train) {
        var manager = train.getStorage();
        var blocks = train.getBlocks();
        if (TrainConfig.debugLogging()) {
            com.mojang.logging.LogUtils.getLogger().info(
                    "[tsutrains] cargo refresh blocks={} itemStores={} tanks={} bulk={} fluidMb={} energyFe={}",
                    blocks.size(), manager.getAllItemStorages().size(), manager.getFluids().storages.size(),
                    TrainConfig.bulk(), TrainConfig.fluid(), TrainConfig.energy());
        }
        manager.getAllItemStorages()
                .forEach(
                        (pos, storage) -> {
                            var cell = blocks.get(pos);
                            if (cell == null) {
                                return;
                            }
                            if (storage instanceof Bin.Load bin
                                    && cell.state().is(Trains.BIN.get())) {
                                bin.limit = TrainConfig.bulk() / cell.state().getValue(Bin.COUNT);
                            }
                            if (storage instanceof Battery.Load battery
                                    && cell.state().is(Trains.CELL.get())) {
                                battery.limit =
                                        TrainConfig.energy() / cell.state().getValue(Battery.COUNT);
                            }
                        });
        manager.getFluids()
                .storages
                .forEach(
                        (pos, storage) -> {
                            var cell = blocks.get(pos);
                            if (storage instanceof TankLimit tank
                                    && cell != null
                                    && cell.state().is(Trains.VESSEL.get())) {
                                tank.tsu$setCapacity(
                                        TrainConfig.fluid() / cell.state().getValue(Vessel.COUNT));
                            }
                        });
    }

    public static boolean isBulkStack(TrainCargoManager manager, ItemStack stack) {
        for (var storage : manager.getAllItemStorages().values()) {
            if (storage instanceof Bin.Load bin && bin.getStackInSlot(0) == stack) {
                return true;
            }
        }
        return false;
    }

    // Only the synchronous handshake needs the moving end's local coordinates.
    public static final ScopedValue<MovementContext> CONNECTING = ScopedValue.newInstance();

    private static BlockPos target(boolean liquid) {
        var ctx = CONNECTING.get();
        var blocks = ctx.contraption.getBlocks();
        // Two blocks down is a side floor tile or a central shell tile.
        // The floor under a roof socket can be occupied by a bogey.
        var reference = ctx.localPos.below(2);
        var panel = blocks.get(reference);
        if (panel == null
                || !(panel.state().getBlock() instanceof Engine engine)
                || !(liquid ? engine.stock.tanker() : engine.stock.freight())) {
            return null;
        }
        var back = panel.state().getValue(Engine.BACK);
        int row = Engine.cell(panel.state()) % Layout.AREA / Layout.WIDTH;
        return Engine.origin(panel.state(), reference)
                .relative(back.getClockWise(), Layout.CENTER)
                .relative(
                        back,
                        liquid ? Cargo.tankRow(engine.stock, row) : Cargo.binRow(engine.stock, row))
                .above();
    }

    public static CombinedInvWrapper items(CombinedInvWrapper all) {
        if (!CONNECTING.isBound()) {
            return all;
        }
        var target = target(false);
        var manager = CONNECTING.get().contraption.getStorage();
        if (target != null && manager.getAllItemStorages().get(target) instanceof Goods.Load hold) {
            return new CombinedInvWrapper(hold.onTrain(manager));
        }
        if (target != null && manager.getAllItemStorages().get(target) instanceof Bin.Load bin) {
            return new CombinedInvWrapper(bin.onTrain(manager));
        }
        return new CombinedInvWrapper(new ItemStackHandler(0));
    }

    public static MountedFluidStorageWrapper select(MountedFluidStorageWrapper all) {
        if (!CONNECTING.isBound()) {
            return all;
        }
        var ctx = CONNECTING.get();
        var blocks = ctx.contraption.getBlocks();
        var target = target(true);
        if (target == null) {
            return new MountedFluidStorageWrapper(ImmutableMap.of());
        }
        if (blocks.get(target) == null || !blocks.get(target).state().is(Trains.VESSEL.get())) {
            return new MountedFluidStorageWrapper(ImmutableMap.of());
        }
        return vessel(ctx.contraption.getStorage(), target);
    }

    static MountedFluidStorageWrapper vessel(MountedStorageManager manager, BlockPos target) {
        var storage = manager.getFluids().storages.get(target);
        if (storage == null) {
            return new MountedFluidStorageWrapper(ImmutableMap.of());
        }
        return new MountedFluidStorageWrapper(ImmutableMap.of(target, storage)) {
            private void changed(FluidAction action, int amount) {
                if (action.execute() && amount > 0 && manager instanceof TrainCargoManager train) {
                    ((CargoChange) train).tsu$changeDetected();
                }
            }

            @Override
            public int fill(FluidStack fluid, FluidAction action) {
                int amount = super.fill(fluid, action);
                changed(action, amount);
                return amount;
            }

            @Override
            public FluidStack drain(FluidStack fluid, FluidAction action) {
                var result = super.drain(fluid, action);
                changed(action, result.getAmount());
                return result;
            }

            @Override
            public FluidStack drain(int amount, FluidAction action) {
                var result = super.drain(amount, action);
                changed(action, result.getAmount());
                return result;
            }
        };
    }
}
