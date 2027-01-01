package su.tactics.tsufixes.nc;

import igentuman.nc.container.UniversalProcessorContainer;
import igentuman.nc.handler.fluid.FluidStackHandler;
import igentuman.nc.setup.ModEntries;
import igentuman.nc.util.SlotDef;
import igentuman.nc.util.SlotsLayout;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MobBucketItem;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;

/** Vanilla menu-button protocol; no arbitrary BlockPos or stack comes from the network. */
public final class ManualFluids {
    // Disjoint from 0.2.11: never reinterpret its Shift+left discard as a new gesture or vice versa.
    private static final int PREFIX = 0x54534800;
    private static final int MAX_TANK = 127;
    private static final ResourceKey<Item> DROPPER = ResourceKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("mekanism", "gauge_dropper"));

    public enum Action {
        TAKE(0), POUR(1), TAKE_MAX(2), POUR_MAX(3), CLEAR(4);
        final int code;
        Action(int code) { this.code = code; }
    }

    public static boolean isButton(int id) {
        return action(id) != null;
    }

    public static int button(int tank, Action action) {
        if (tank < 0 || tank > MAX_TANK) throw new IllegalArgumentException("Invalid tank index");
        return PREFIX + (action.code << 8) + tank;
    }

    static Action action(int id) {
        if ((id & 255) > MAX_TANK) return null;
        return switch ((id - PREFIX) >>> 8) {
            case 0 -> Action.TAKE;
            case 1 -> Action.POUR;
            case 2 -> Action.TAKE_MAX;
            case 3 -> Action.POUR_MAX;
            case 4 -> Action.CLEAR;
            default -> null;
        };
    }

    static int tank(int id) {
        return id & MAX_TANK;
    }

    public static Action actionForClick(ItemStack cursor, int button, boolean shifted, boolean control) {
        if (cursor.isEmpty() || cursor.getItem() instanceof MobBucketItem) return null;
        if (control) return shifted && button == 0 && isDropper(cursor) ? Action.CLEAR : null;
        return switch (button) {
            case 0 -> shifted ? Action.TAKE_MAX : Action.TAKE;
            case 1 -> shifted ? Action.POUR_MAX : Action.POUR;
            default -> null;
        };
    }

    private static boolean isDropper(ItemStack cursor) {
        return cursor.getCount() == 1 && cursor.is(holder -> holder.is(DROPPER));
    }

    record TankLayout(SlotsLayout layout, int inputs, int outputs, int itemInputs, int itemOutputs) {
        SlotDef slot(int tank) {
            if (tank < 0 || tank >= inputs + outputs || tank > MAX_TANK) return null;
            int index = itemInputs + tank + (tank >= inputs ? itemOutputs : 0);
            return index < layout.slots.size() ? layout.slots.get(index) : null;
        }

        int tankAt(double x, double y) {
            int hit = -1;
            for (int tank = 0; tank < inputs + outputs; ++tank) {
                var def = slot(tank);
                if (def != null && x >= def.x && x < def.x + 16 && y >= def.y && y < def.y + 16) {
                    if (hit != -1) return -1;
                    hit = tank;
                }
            }
            return hit;
        }
    }

    private static TankLayout layout(UniversalProcessorContainer menu) {
        var be = menu.getBlockEntity();
        var layout = menu.getLayout();
        var entry = be == null ? null : ModEntries.get(be.name);
        if (layout == null || entry == null || entry.fluidCap() == null) return null;
        return new TankLayout(layout, entry.fluidCap().inputTanks.size(), entry.fluidCap().outputTanks.size(),
                entry.itemCap() == null ? 0 : entry.itemCap().inputSlots,
                entry.itemCap() == null ? 0 : entry.itemCap().outputSlots);
    }

    public static int tankAt(UniversalProcessorContainer menu, double x, double y) {
        var layout = layout(menu);
        return layout == null ? -1 : layout.tankAt(x, y);
    }

    public static boolean handle(UniversalProcessorContainer menu, ServerPlayer player, int id) {
        Action action = action(id);
        if (action == null || player.containerMenu != menu || !player.isAlive() || player.isSpectator()) return false;
        var be = menu.getBlockEntity();
        if (be == null || be.isRemoved()) return false;
        var level = player.serverLevel();
        var pos = be.getBlockPos();
        if (be.getLevel() != level || level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getZ())) == null || level.getBlockEntity(pos) != be
                || !menu.stillValid(player) || !be.hasFluidTanks()) return false;
        int tank = tank(id);
        var layout = layout(menu);
        if (layout == null || layout.slot(tank) == null) return false;
        FluidStackHandler tanks = be.contentHandler.getFluidHandler().getInternalHandler();
        if (tank >= tanks.getTanks()) return false;
        ItemStack cursor = menu.getCarried();
        Runnable syncTank = () -> {
            var state = be.getBlockState();
            // Synchronize even when redstone pauses the NC ticker. Vanilla syncs the menu on true.
            level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        };
        if (action == Action.CLEAR) {
            // Ctrl+Shift is a screen gesture, not a permission. Validate the item and rights here.
            if (!clear(tanks, tank, cursor, () -> FluidMenuAccess.allows(player, pos, true))) return false;
            syncTank.run();
            return true;
        }
        if (cursor.isEmpty() || cursor.getItem() instanceof MobBucketItem
                || !FluidMenuAccess.allows(player, pos, false)) return false;
        ItemStack one = cursor.copyWithCount(1);
        IFluidHandlerItem item = one.getCapability(Capabilities.FluidHandler.ITEM);
        if (item == null) return false;
        Plan plan = stage(tanks, tank, item, action, cursor.getItem() instanceof BucketItem);
        if (plan == null) return false;

        Inventory inv = player.getInventory();
        boolean needsSlot = cursor.getCount() > 1 && !plan.container.isEmpty();
        int destination = needsSlot ? outputSlot(inv, plan.container) : -1;
        if (needsSlot && destination < 0) return false; // No dropping or moving the unprocessed cursor stack.

        return commitTransfer(tanks, tank, plan, () -> {
            if (cursor.getCount() == 1) menu.setCarried(plan.container);
            else {
                menu.setCarried(cursor.copyWithCount(cursor.getCount() - 1));
                if (destination >= 0) {
                    ItemStack existing = inv.getItem(destination);
                    inv.setItem(destination, existing.isEmpty() ? plan.container : existing.copyWithCount(existing.getCount() + 1));
                    inv.setChanged();
                }
            }
            syncTank.run();
        }, sound -> level.playSound(null, pos, sound, SoundSource.BLOCKS, 1.0F, 1.0F));
    }

    static boolean clear(FluidStackHandler tanks, int tank, ItemStack cursor, BooleanSupplier permitted) {
        if (!isDropper(cursor) || tank < 0 || tank >= tanks.getTanks() || tanks.getFluidInTank(tank).isEmpty()
                || !permitted.getAsBoolean()) return false;
        tanks.voidTank(tank); // Indexed NC handler, with the normal dirty callback; no item or sided IO involved.
        return true;
    }

    static boolean commitTransfer(FluidStackHandler tanks, int tank, Plan plan, Runnable publish,
                                  Consumer<SoundEvent> play) {
        // Main-thread transaction on NC's indexed internal handler. The item EXECUTE only touched the detached copy.
        FluidStack before = tanks.getFluidInTank(tank).copy();
        int amount = plan.fluid.getAmount();
        FluidStack expected = plan.intoTank ? plan.fluid.copyWithAmount(before.getAmount() + amount)
                : before.copyWithAmount(before.getAmount() - amount);
        boolean exact = plan.intoTank ? tanks.fillTank(tank, plan.fluid.copy(), FluidAction.EXECUTE) == amount
                : sameTransfer(plan.fluid, tanks.drainTank(tank, amount, FluidAction.EXECUTE));
        FluidStack actual = tanks.getFluidInTank(tank);
        if (!exact || !FluidStack.matches(expected, actual)) {
            if (!FluidStack.matches(before, actual)) tanks.setFluidInTank(tank, before);
            return false;
        }
        publish.run();
        var action = plan.intoTank ? SoundActions.BUCKET_EMPTY : SoundActions.BUCKET_FILL;
        SoundEvent sound = plan.fluid.getFluidType().getSound(plan.fluid, action);
        play.accept(sound != null ? sound : plan.intoTank ? SoundEvents.BUCKET_EMPTY : SoundEvents.BUCKET_FILL);
        return true;
    }

    static int outputSlot(Inventory inv, ItemStack result) {
        int empty = -1;
        for (int i = 0; i < inv.items.size(); ++i) {
            ItemStack inSlot = inv.getItem(i);
            if (inSlot.isEmpty()) {
                if (empty < 0) empty = i;
            } else if (ItemStack.isSameItemSameComponents(inSlot, result) && inSlot.getCount() < inSlot.getMaxStackSize()) {
                return i;
            }
        }
        return empty;
    }

    // Only the detached one-item container is executed while planning. Machine and cursor are untouched here.
    static Plan stage(FluidStackHandler tanks, int tank, IFluidHandlerItem item, Action action, boolean bucket) {
        if (action == null || action == Action.CLEAR) return null;
        boolean intoTank = action == Action.POUR || action == Action.POUR_MAX;
        boolean maximum = action == Action.TAKE_MAX || action == Action.POUR_MAX;
        int limit = bucket || !maximum ? 1000 : Integer.MAX_VALUE;
        FluidStack source = intoTank ? item.drain(limit, FluidAction.SIMULATE)
                : tanks.drainTank(tank, limit, FluidAction.SIMULATE);
        if (source.isEmpty() || source.getAmount() > limit) return null;
        long before = storedAmount(item, source);
        int goal = source.getAmount();
        if (intoTank) {
            // Some item handlers report only their per-call rate. Ask NC about the aggregate once.
            int offered = (int) Math.min(before, limit);
            if (offered < goal) return null;
            goal = tanks.fillTank(tank, source.copyWithAmount(offered), FluidAction.SIMULATE);
            if (goal > offered) return null;
        }
        if (goal <= 0 || (bucket && goal != 1000)) return null;
        int total = 0;
        // Bound server work even for pathological 1 mB handlers. Never repeat an actual NC commit.
        for (int step = 0; total < goal && step < 256; step++) {
            FluidStack request = source.copyWithAmount(goal - total);
            int amount;
            if (intoTank) {
                FluidStack part = item.drain(request.copy(), FluidAction.SIMULATE);
                if (part.isEmpty()) break;
                if (!FluidStack.isSameFluidSameComponents(source, part)) return null;
                amount = part.getAmount();
            } else {
                amount = item.fill(request.copy(), FluidAction.SIMULATE);
                if (amount == 0) break;
            }
            if (amount <= 0 || amount > goal - total || (bucket && amount != 1000)) return null;
            FluidStack part = source.copyWithAmount(amount);
            if (intoTank ? !sameTransfer(part, item.drain(part.copy(), FluidAction.EXECUTE))
                    : item.fill(part.copy(), FluidAction.EXECUTE) != amount) return null;
            total += amount;
            // Creative tanks may report success without changing the item.
            if (storedAmount(item, source) - before != (intoTank ? -total : total)) return null;
        }
        if (total == 0) return null;
        FluidStack moved = source.copyWithAmount(total);
        if (intoTank && total != goal && tanks.fillTank(tank, moved.copy(), FluidAction.SIMULATE) != total) return null;
        ItemStack result = item.getContainer().copy();
        if (result.getCount() > 1 || result.getItem() instanceof MobBucketItem) return null;
        return new Plan(moved, result, intoTank);
    }

    private static long storedAmount(IFluidHandlerItem item, FluidStack fluid) {
        long amount = 0;
        for (int i = 0, count = item.getTanks(); i < count; ++i) {
            FluidStack stored = item.getFluidInTank(i);
            if (!stored.isEmpty() && FluidStack.isSameFluidSameComponents(fluid, stored)) amount += stored.getAmount();
        }
        return amount;
    }

    private static boolean sameTransfer(FluidStack expected, FluidStack actual) {
        return !actual.isEmpty() && actual.getAmount() == expected.getAmount()
                && FluidStack.isSameFluidSameComponents(expected, actual);
    }

    record Plan(FluidStack fluid, ItemStack container, boolean intoTank) {}
    private ManualFluids() {}
}
