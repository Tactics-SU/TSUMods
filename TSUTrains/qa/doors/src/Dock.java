package dk.trains.wagon.infrastructure;

import com.mrh0.createaddition.blocks.portable_energy_interface.PortableEnergyInterfaceMovement;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceBlockEntity;
import com.simibubi.create.content.contraptions.actors.psi.PortableStorageInterfaceMovement;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.schedule.condition.CargoThresholdCondition;
import com.simibubi.create.content.trains.schedule.condition.FluidThresholdCondition;
import com.simibubi.create.content.trains.schedule.condition.ItemThresholdCondition;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

final class Dock {
    static final boolean goods = Boolean.getBoolean("qa.goods");
    static final boolean battery = Boolean.getBoolean("qa.battery");
    static final boolean fluid = Loop06.fluid, bulk = Boolean.getBoolean("qa.bulk");

    static BlockState interfaceState() {
        return battery
                ? Battery.port().defaultBlockState()
                : fluid
                        ? AllBlocks.PORTABLE_FLUID_INTERFACE.getDefaultState()
                        : AllBlocks.PORTABLE_STORAGE_INTERFACE.getDefaultState();
    }

    static int last;
    static final int[] balance = new int[4];
    static int concurrent;

    static void threshold(ServerLevel level, int expected, boolean stacks, Item filter) {
        CargoThresholdCondition condition =
                fluid ? new FluidThresholdCondition() : new ItemThresholdCondition();
        condition.getData().putInt("Measure", stacks ? 1 : 0);
        condition.getData().putInt("Operator", fluid ? 0 : 2);
        condition.setItem(0, new ItemStack(filter));
        for (int offset : fluid ? new int[] {-1, 1} : new int[] {0, 1}) {
            condition.getData().putString("Threshold", Integer.toString(expected + offset));
            var tag = new CompoundTag();
            boolean pass = condition.lazyTickCompletion(level, Loop06.train, tag);
            if (pass != (offset <= 0) || tag.getInt("CurrentDisplay") != expected) {
                throw new IllegalStateException(
                        "Schedule "
                                + filter
                                + " stacks="
                                + stacks
                                + " expected="
                                + expected
                                + " "
                                + tag
                                + " pass="
                                + pass);
            }
        }
    }

    static final Set<String> captured = new HashSet<>();
    static final int[] rows = {3, 8, 13, 18};

    static void client(Minecraft mc, int n) {
        if (last == n) {
            return;
        }
        last = n;
        String view =
                n >= 415 && n < 425
                        ? "moving"
                        : n >= 55 && n < 65
                                ? "roof-idle"
                                : n >= 85 && n < 97
                                        ? "front-idle"
                                        : n >= 120 && n < 133
                                                ? "side-idle"
                                                : n >= 165 && n < 178
                                                        ? "side-active"
                                                        : n >= 200 && n < 212
                                                                ? "roof-active"
                                                                : n >= 235 && n < 247
                                                                        ? "front-active"
                                                                        : n >= 270 && n < 282
                                                                                ? "wide"
                                                                                : n >= 305
                                                                                                && n
                                                                                                        < 317
                                                                                        ? "detail"
                                                                                        : null;
        if (("moving".equals(view) || "roof-active".equals(view)) && !captured.contains(view)) {
            int ports = 0;
            for (var entity : mc.level.entitiesForRendering()) {
                if (!(entity instanceof CarriageContraptionEntity car)
                        || car.getContraption() == null) {
                    continue;
                }
                for (var actor : car.getContraption().getActors()) {
                    var ctx = actor.getRight();
                    if (ctx == null
                            || !ctx.state.is(
                                    battery
                                            ? Battery.port()
                                            : (fluid ? Trains.FLUID_PORT : Trains.CARGO_PORT)
                                                    .get())) {
                        continue;
                    }
                    float extension =
                            battery
                                    ? PortableEnergyInterfaceMovement.getAnimation(ctx).getValue(1)
                                    : PortableStorageInterfaceMovement.getAnimation(ctx)
                                            .getValue(1);
                    float expected = "moving".equals(view) ? 0f : .5f;
                    if (Math.abs(extension - expected) > .001f) {
                        throw new IllegalStateException(
                                view + " port " + ctx.localPos + " extension=" + extension);
                    }
                    ports++;
                }
            }
            if (ports != 12) {
                throw new IllegalStateException("missing ports " + ports);
            }
            System.out.println("PORT CHECK " + view + " count=" + ports);
        }
        if (view != null && captured.add(view)) {
            Screenshot.grab(
                    mc.gameDirectory,
                    (goods
                                    ? "goods-"
                                    : battery
                                            ? "fe-"
                                            : fluid ? "liquid-" : bulk ? "bulk-" : "port-")
                            + view
                            + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
        }
        if (!goods && !battery && !fluid && !bulk && n >= 133 && n < 164) {
            Screenshot.grab(
                    mc.gameDirectory,
                    "travel-" + n + ".png",
                    mc.getMainRenderTarget(),
                    System.out::println);
        }
    }

    static void tick(ServerLevel l, ServerPlayer pl, int n) {
        var o = Loop06.base;
        if (n == 26) {
            for (int z = 0; z <= 22; z++) {
                for (int x = -9; x <= 9; x++) {
                    if (Math.abs(x) >= 3) {
                        l.setBlockAndUpdate(
                                o.offset(x, 0, z), Blocks.POLISHED_ANDESITE.defaultBlockState());
                        l.setBlockAndUpdate(
                                o.offset(x, 1, z),
                                (Math.abs(x) == 3 ? Blocks.YELLOW_TERRACOTTA : Blocks.SMOOTH_STONE)
                                        .defaultBlockState());
                    }
                }
            }
            for (int z : rows) {
                for (int s : new int[] {-1, 1}) {
                    var p = o.offset(s * 4, 3, z);
                    l.setBlockAndUpdate(p.below(), Blocks.GRAY_CONCRETE.defaultBlockState());
                    l.setBlockAndUpdate(
                            p,
                            interfaceState()
                                    .setValue(
                                            DirectionalBlock.FACING,
                                            s < 0 ? Direction.EAST : Direction.WEST));
                    l.setBlockAndUpdate(
                            p.offset(s, 0, 0),
                            fluid
                                    ? AllBlocks.FLUID_TANK.getDefaultState()
                                    : Blocks.BARREL.defaultBlockState());
                }
                for (int y = 2; y <= 8; y++) {
                    l.setBlockAndUpdate(
                            o.offset(6, y, z), Blocks.GRAY_CONCRETE.defaultBlockState());
                }
                for (int x = 0; x < 6; x++) {
                    l.setBlockAndUpdate(
                            o.offset(x, 8, z),
                            (x == 0 ? Blocks.ORANGE_CONCRETE : Blocks.GRAY_CONCRETE)
                                    .defaultBlockState());
                }
                l.setBlockAndUpdate(
                        o.offset(0, 7, z),
                        interfaceState().setValue(DirectionalBlock.FACING, Direction.DOWN));
            }
            pl.teleportTo(l, -3.3, -51.8, 4.7, -45, 10);
        }
        if (n == 66 || n == 213) {
            pl.teleportTo(l, -5.7, -55.65, 5.75, -49, 17);
        }
        if (n == 98) {
            pl.teleportTo(l, -4.65, -56.05, -.45, -23, 14);
        }
        if (n == 132 && battery) {
            for (int z : rows) {
                var cell = (Battery.Store) l.getBlockEntity(o.offset(0, 2, z));
                balance[z / 5] = new int[] {75, 25, 55, 90}[z / 5] * (Battery.QUARTER / 100);
                cell.set(balance[z / 5]);
            }
        }
        if (n == 138) {
            Loop06.assemble(l, pl.getUUID());
        }
        if (n >= 139 && n < 325) {
            int active = 0, moved = 0;
            for (int z : rows) {
                for (Direction d : new Direction[] {Direction.WEST, Direction.UP, Direction.EAST}) {
                    var p = o.offset(0, 3, z).relative(d, 4);
                    if (l.getBlockEntity(p) instanceof PortableStorageInterfaceBlockEntity port
                            && port.canTransfer()) {
                        active++;
                        boolean unload = n >= 175 && d == Direction.EAST;
                        int index = fluid ? z / 10 : bulk || battery || goods ? z / 5 : 0;
                        if (battery) {
                            var cap = l.getCapability(Capabilities.EnergyStorage.BLOCK, p, d);
                            if (cap == null
                                    || cap.getMaxEnergyStored() != Battery.TOTAL / 4
                                    || cap.getEnergyStored() != balance[index]) {
                                throw new IllegalStateException("FE balance " + z + " " + d);
                            }
                            int request = (index + 1) * 20000;
                            int amount =
                                    unload
                                            ? -cap.extractEnergy(request / 2, false)
                                            : cap.receiveEnergy(request, false);
                            balance[index] += amount;
                            if (cap.getEnergyStored() != balance[index]) {
                                throw new IllegalStateException("FE delta");
                            }
                            if (amount != 0) {
                                moved++;
                            }
                            continue;
                        }
                        if (fluid) {
                            var pipe = l.getCapability(Capabilities.FluidHandler.BLOCK, p, d);
                            if (pipe != null && pipe.getTanks() == 1) {
                                var type = z < 10 ? Fluids.WATER : Fluids.LAVA;
                                var batch = new FluidStack(type, unload ? 500 : 750);
                                var execute = IFluidHandler.FluidAction.EXECUTE;
                                int delta =
                                        unload
                                                ? -pipe.drain(batch, execute).getAmount()
                                                : pipe.fill(batch, execute);
                                balance[index] += delta;
                                if (delta == (unload ? -500 : 750)) {
                                    moved++;
                                }
                                if (pipe.getFluidInTank(0).getAmount() != balance[index]) {
                                    throw new IllegalStateException("fluid balance " + z);
                                }
                                if (n % 20 == 0 && d == Direction.UP) {
                                    long amount = 0, capacity = 0;
                                    for (int i = 0; i < pipe.getTanks(); i++) {
                                        amount += pipe.getFluidInTank(i).getAmount();
                                        capacity += pipe.getTankCapacity(i);
                                    }
                                    System.out.println(
                                            "LIQUID "
                                                    + n
                                                    + " row="
                                                    + z
                                                    + " mB="
                                                    + amount
                                                    + "/"
                                                    + capacity
                                                    + " fluid="
                                                    + pipe.getFluidInTank(0).getFluid());
                                    if (n >= 180
                                            && (capacity != 512000
                                                    || pipe.getFluidInTank(0).getFluid() != type)) {
                                        throw new IllegalStateException("Wrong port routing " + z);
                                    }
                                }
                            }
                            continue;
                        }
                        var h = l.getCapability(Capabilities.ItemHandler.BLOCK, p, d);
                        if (goods) {
                            if (h == null || h.getSlots() != Goods.QUARTER) {
                                throw new IllegalStateException("goods section size");
                            }
                            Item item =
                                    new Item[] {
                                                Items.COPPER_INGOT,
                                                Items.GOLD_INGOT,
                                                Items.DIAMOND,
                                                Items.REDSTONE
                                            }
                                            [index];
                            int amount = unload ? 64 : 32;
                            int slot = unload ? balance[index] / 64 - 1 : balance[index] / 64;
                            if (slot < 0) {
                                continue;
                            }
                            if (unload) {
                                var taken = h.extractItem(slot, amount, false);
                                if (taken.getCount() != amount || !taken.is(item)) {
                                    throw new IllegalStateException("goods extract " + slot);
                                }
                            } else if (!h.insertItem(slot, new ItemStack(item, amount), false)
                                    .isEmpty()) {
                                throw new IllegalStateException("goods insert " + slot);
                            }
                            balance[index] += unload ? -amount : amount;
                            if (n == 159 && d == Direction.UP) {
                                for (int t = 0; t < index * 42; t++) {
                                    h.insertItem(
                                            215 - t,
                                            new ItemStack(Items.AMETHYST_SHARD, 64),
                                            false);
                                }
                            }
                            moved++;
                            continue;
                        }
                        if (h != null && h.getSlots() == 1) {
                            Item item =
                                    bulk
                                            ? new Item[] {
                                                        Items.COPPER_INGOT,
                                                        Items.GOLD_INGOT,
                                                        Items.DIAMOND,
                                                        Items.REDSTONE
                                                    }
                                                    [z / 5]
                                            : Items.COPPER_INGOT;
                            var result =
                                    unload
                                            ? h.extractItem(0, 5, false)
                                            : h.insertItem(0, new ItemStack(item, 8), false);
                            if (unload && !result.isEmpty() && !result.is(item)) {
                                throw new IllegalStateException("item type " + z);
                            }
                            int delta = unload ? -result.getCount() : 8 - result.getCount();
                            balance[index] += delta;
                            if (delta == (unload ? -5 : 8)) {
                                moved++;
                            }
                            if (h.getStackInSlot(0).getCount() != balance[index]) {
                                throw new IllegalStateException("item balance " + z);
                            }
                            if (n == 324 && !fluid && !bulk && z == 18 && d == Direction.EAST) {
                                var load = new ItemStack(item, 64);
                                while (balance[0] < Bin.TOTAL) {
                                    int accepted =
                                            64 - h.insertItem(0, load.copy(), false).getCount();
                                    if (accepted <= 0) {
                                        throw new IllegalStateException("early full " + balance[0]);
                                    }
                                    balance[0] += accepted;
                                }
                                if (!h.insertItem(0, load, true).is(item)
                                        || h.getStackInSlot(0).getCount() != Bin.TOTAL) {
                                    throw new IllegalStateException("overflow");
                                }
                                threshold(l, Bin.TOTAL, false, item);
                                threshold(l, Bin.TOTAL / 64, true, item);
                                System.out.println(
                                        "FULL SCHEDULE OK items="
                                                + Bin.TOTAL
                                                + " stacks="
                                                + Bin.TOTAL / 64);
                            }
                            if (d == Direction.UP && n == 275) {
                                System.out.println(
                                        "BIN DOCK "
                                                + z
                                                + " "
                                                + h.getStackInSlot(0)
                                                + " / "
                                                + h.getSlotLimit(0));
                            }
                        }
                    }
                }
            }
            if (n >= 175 && moved == 12) {
                concurrent++;
            }
            if (!battery && n >= 180 && n % 20 == 0) {
                threshold(
                        l,
                        fluid ? balance[0] / 1000 : balance[0],
                        false,
                        fluid ? Items.WATER_BUCKET : Items.COPPER_INGOT);
                if (!fluid) {
                    threshold(l, balance[0] / 64, true, Items.COPPER_INGOT);
                }
                System.out.println("SCHEDULE OK " + Arrays.toString(balance));
            }
            if (n % 5 == 0) {
                System.out.println("DOCK " + n + " active=" + active + " transfer=" + moved);
            }
        }
        if (n == 179) {
            pl.teleportTo(l, -3.3, -51.8, 4.7, -45, 10);
        }
        if (n == 248) {
            pl.teleportTo(l, -14, -50, -2, -51, 19);
        }
        if (n == 283) {
            if (fluid) {
                pl.teleportTo(l, -6, -55.8, 5.5, -120, 12);
            } else {
                pl.teleportTo(l, -3, -56.8, .4, -2, 4);
            }
        }
        if (battery && n == 325) {
            System.out.println("FE DOCK " + concurrent + " " + Arrays.toString(balance));
        }
        if (n == 325 && concurrent < 100) {
            throw new IllegalStateException("concurrent ticks " + concurrent);
        }
        if (n == 350) {
            Loop06.train.leaveStation();
        }
        if (n >= 350) {
            var train = Loop06.train;
            train.manualTick = true;
            train.speed = train.targetSpeed = .42;
            if (n >= 385) {
                var car = train.carriages.getLast().anyAvailableEntity();
                double center =
                        car.getContraption().getBlocks().keySet().stream()
                                .filter(
                                        pos ->
                                                car.getContraption()
                                                        .getBlocks()
                                                        .get(pos)
                                                        .state()
                                                        .is(
                                                                goods
                                                                        ? Trains.HOLD.get()
                                                                        : Trains.GAUGE.get()))
                                .mapToDouble(pos -> car.toGlobalVector(Vec3.atCenterOf(pos), 1).z)
                                .average()
                                .orElseThrow();
                pl.teleportTo(l, -14, -56.0, center, -90, 6);
                if (n % 10 == 0) {
                    System.out.println(
                            "MOVING "
                                    + center
                                    + " concurrent="
                                    + concurrent
                                    + " balance="
                                    + Arrays.toString(balance));
                }
            }
        }
        if (n == 432) {
            BerPhoto.finished = true;
        }
    }
}
