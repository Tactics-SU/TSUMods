package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;

import dk.trains.readout.presentation.internal.GoodsView;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class GoodsMenu extends AbstractContainerMenu implements GoodsView {

    public static final Supplier<MenuType<GoodsMenu>> TYPE =
            BinMenu.MENUS.register(
                    "goods",
                    () ->
                            IMenuTypeExtension.create(
                                    (id, inv, buf) ->
                                            new GoodsMenu(
                                                    id,
                                                    inv,
                                                    new Goods.Load[buf.readVarInt()],
                                                    buf.readVarInt(),
                                                    buf.readVarInt(),
                                                    p -> true,
                                                    buf.readVarInt())));

    static void init() {}

    static boolean open(
            Player player,
            BlockState body,
            BlockPos pos,
            AbstractContraptionEntity entity,
            Stock stock) {
        if (player.level().isClientSide) {
            return true;
        }
        if (!(player instanceof ServerPlayer server) || player.isSpectator()) {
            return false;
        }
        int divisions = stock.bins();
        int index = (Engine.cell(body) % Layout.AREA / Layout.WIDTH) / (Layout.LENGTH / divisions);
        boolean single = Sections.single(player.level(), body, pos, entity);
        int n = single ? 1 : divisions, offset = single ? index : 0;
        var loads = new Goods.Load[n];
        var level = player.level();
        for (int i = 0; i < n; i++) {
            var p = Bin.position(body, pos, stock, offset + i);
            if (entity == null) {
                if (!(level.getBlockEntity(p) instanceof Goods.Store store)) {
                    return false;
                }
                loads[i] = store.load;
            } else {
                var manager = entity.getContraption().getStorage();
                if (!(manager.getAllItemStorages().get(p) instanceof Goods.Load hold)) {
                    return false;
                }
                loads[i] = hold.onTrain(manager);
            }
        }
        Predicate<Player> valid =
                p -> {
                    if (p.level() != level || p.isSpectator()) {
                        return false;
                    }
                    if (entity != null) {
                        if (!entity.isAlive()
                                || entity.level() != level
                                || p.distanceToSqr(entity.toGlobalVector(Vec3.atCenterOf(pos), 1))
                                        >= TrainConfig.reachSquared()) {
                            return false;
                        }
                        var all = entity.getContraption().getStorage().getAllItemStorages();
                        for (int i = 0; i < n; i++) {
                            if (all.get(Bin.position(body, pos, stock, offset + i)) != loads[i]) {
                                return false;
                            }
                        }
                    } else {
                        if (p.distanceToSqr(Vec3.atCenterOf(pos)) >= TrainConfig.reachSquared()) {
                            return false;
                        }
                        for (int i = 0; i < n; i++) {
                            if (!(level.getBlockEntity(Bin.position(body, pos, stock, offset + i))
                                            instanceof Goods.Store store)
                                    || store.load != loads[i]) {
                                return false;
                            }
                        }
                    }
                    return true;
                };
        server.openMenu(
                new SimpleMenuProvider(
                        (id, inv, p) -> new GoodsMenu(id, inv, loads, index, divisions, valid),
                        Component.translatable("block.tsutrains.goods")),
                buf -> {
                    buf.writeVarInt(n);
                    buf.writeVarInt(index);
                    buf.writeVarInt(divisions);
                    buf.writeVarInt(width(loads));
                });
        return true;
    }

    private static int width(Goods.Load[] loads) {
        return Arrays.stream(loads).mapToInt(Goods.Load::getSlots).max().orElseThrow();
    }

    private final Goods.Load[] loads;
    final Predicate<Player> valid;
    private final int sectionSize, totalSlots;
    private final DataSlot selected = DataSlot.standalone();
    private int revision;
    private final String sectionLabel;

    GoodsMenu(int id, Inventory inv, Goods.Load[] loads, int focus, Predicate<Player> valid) {
        this(id, inv, loads, focus, loads.length, valid);
    }

    GoodsMenu(
            int id,
            Inventory inv,
            Goods.Load[] loads,
            int focus,
            int divisions,
            Predicate<Player> valid) {
        this(
                id,
                inv,
                loads,
                focus,
                divisions,
                valid,
                loads[0] == null ? TrainConfig.slots() / divisions : width(loads));
    }

    private GoodsMenu(
            int id,
            Inventory inv,
            Goods.Load[] loads,
            int focus,
            int divisions,
            Predicate<Player> valid,
            int size) {
        super(TYPE.get(), id);
        sectionLabel = loads.length < divisions ? Sections.label(focus, divisions) : null;
        if (sectionLabel != null) {
            focus = 0;
        }
        this.valid = valid;
        this.loads = loads;
        sectionSize = size;
        totalSlots = sectionSize * loads.length;
        selected.set(focus);
        addDataSlot(selected);
        for (int i = 0; i < loads.length; i++) {
            if (loads[i] == null) {
                // All sections share a stride in the menu even when only one has excess stacks.
                loads[i] = new Goods.Load(sectionSize, List.of(), 32 / divisions);
                if (loads[i].getSlots() != sectionSize) {
                    loads[i].slots.setSize(sectionSize);
                }
            }
            for (int j = 0; j < sectionSize; j++) {
                addSlot(new CargoSlot(i * sectionSize + j, 0, 0));
            }
        }
        for (int i = 0; i < 36; i++) {
            addSlot(new Slot(inv, (9 + i) % 36, 0, 0));
        }
    }

    public int section() {
        return selected.get();
    }

    // Network indices always address the original storage, regardless of filter and scroll.
    private final ItemStackHandler padding = new ItemStackHandler(1);

    private final class CargoSlot extends SlotItemHandler {
        final int compartment;
        private boolean visible = true;

        CargoSlot(int id, int x, int y) {
            super(
                    id % sectionSize < loads[id / sectionSize].getSlots()
                            ? loads[id / sectionSize]
                            : padding,
                    id % sectionSize < loads[id / sectionSize].getSlots() ? id % sectionSize : 0,
                    x,
                    y);
            compartment = id / sectionSize;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return getItemHandler() != padding
                    && loads[compartment].accepts(getSlotIndex())
                    && super.mayPlace(stack);
        }

        @Override
        public boolean isActive() {
            return visible && compartment == section();
        }

        @Override
        public void setChanged() {
            revision++;
            if (getItemHandler() != padding) {
                loads[compartment].touch(getSlotIndex());
            }
        }

        @Override
        public int getMaxStackSize(ItemStack stack) {
            return Math.min(64, stack.getMaxStackSize());
        }
    }

    // Vanilla slot coordinates are final. Only the client replaces the view at an existing index.
    public void position(int id, int x, int y) {
        Slot old = getSlot(id);
        if (old.x != x || old.y != y) {
            Slot view =
                    id < totalSlots
                            ? new CargoSlot(id, x, y)
                            : new Slot(old.container, old.getContainerSlot(), x, y);
            view.index = id;
            slots.set(id, view);
        }
        if (getSlot(id) instanceof CargoSlot cargo) {
            cargo.visible = true;
        }
    }

    @Override
    public boolean stillValid(Player p) {
        return valid.test(p);
    }

    @Override
    public boolean clickMenuButton(Player p, int id) {
        if (!stillValid(p) || !getCarried().isEmpty()) {
            return false;
        }
        if (id >= 0 && id < loads.length) {
            selected.set(id);
            return true;
        }
        if (id != SORT) {
            return false;
        }
        if (!p.level().isClientSide) {
            var hold = loads[section()];
            var entries = hold.contents();
            entries.sort(
                    Comparator.comparing(e -> BuiltInRegistries.ITEM.getKey(e.stack().getItem())));
            int i = 0;
            for (var e : entries) {
                hold.setStackInSlot(i++, e.stack());
            }
            while (i < hold.getSlots()) {
                hold.setStackInSlot(i++, ItemStack.EMPTY);
            }
        }
        return true;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack item, Slot slot) {
        return (slot.index >= totalSlots || slot.index / sectionSize == section())
                && super.canTakeItemForPickAll(item, slot);
    }

    @Override
    public void clicked(int id, int button, ClickType type, Player player) {
        if (!stillValid(player) || id >= slots.size() || id >= 0 && !getSlot(id).isActive()) {
            return;
        }
        super.clicked(id, button, type, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int id) {
        if (!stillValid(player) || id < 0 || id >= slots.size()) {
            return ItemStack.EMPTY;
        }
        var slot = getSlot(id);
        if (!slot.isActive() || !slot.hasItem() || !slot.mayPickup(player)) {
            return ItemStack.EMPTY;
        }
        var stack = slot.getItem();
        var before = stack.copy();
        int start = section() * sectionSize;
        // Vanilla shift-click merges partial stacks without checking mayPlace.
        if (id >= totalSlots && loads[section()].getSlots() > loads[section()].limit) {
            var hold = loads[section()];
            var rest = stack.copy();
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < hold.getSlots() && !rest.isEmpty(); i++) {
                    if (hold.getStackInSlot(i).isEmpty() == (pass == 1)) {
                        rest = hold.insertItem(i, rest, false);
                    }
                }
            }
            if (rest.getCount() == stack.getCount()) {
                return ItemStack.EMPTY;
            }
            slot.setByPlayer(rest);
            slot.onTake(player, rest);
            return before;
        }
        boolean moved =
                id < totalSlots
                        ? moveItemStackTo(stack, totalSlots, slots.size(), true)
                        : moveItemStackTo(stack, start, start + sectionSize, false);
        if (!moved) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        slot.onTake(player, stack);
        return before;
    }

    @Override
    public int sectionCount() {
        return loads.length;
    }

    @Override
    public int sectionSize() {
        return sectionSize;
    }

    @Override
    public int totalSlots() {
        return totalSlots;
    }

    @Override
    public int revision() {
        return revision;
    }

    @Override
    public int limit(int section) {
        return loads[section].limit;
    }

    @Override
    public int groups(int section) {
        return loads[section].groups();
    }

    @Override
    public int maxGroups(int section) {
        return loads[section].maxGroups;
    }

    @Override
    public String label(int section) {
        return sectionLabel == null ? Integer.toString(section + 1) : sectionLabel;
    }

    @Override
    public boolean isPadding(int section, int slot) {
        var load = loads[section];
        return slot >= load.limit && load.getStackInSlot(slot).isEmpty();
    }

    @Override
    public void hideCargoSlot(int id) {
        ((CargoSlot) getSlot(id)).visible = false;
    }
}
