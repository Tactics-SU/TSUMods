package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;

import dk.trains.readout.presentation.internal.SectionView;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Arrays;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class BinMenu extends AbstractContainerMenu implements SectionView {
    static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, "tsutrains");
    public static final Supplier<MenuType<BinMenu>> TYPE =
            MENUS.register(
                    "cargo_bin",
                    () ->
                            IMenuTypeExtension.create(
                                    (id, inv, buf) ->
                                            new BinMenu(
                                                    id,
                                                    inv,
                                                    new Bin.Load[buf.readVarInt()],
                                                    buf.readVarInt(),
                                                    buf.readVarInt(),
                                                    p -> true,
                                                    buf.readVarIntArray(4))));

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
        var loads = new Bin.Load[n];
        var level = player.level();
        for (int i = 0; i < n; i++) {
            var p = Bin.position(body, pos, stock, offset + i);
            if (entity == null) {
                if (!(level.getBlockEntity(p) instanceof Bin.Store store)) {
                    return false;
                }
                loads[i] = store.load;
            } else {
                var manager = entity.getContraption().getStorage();
                if (!(manager.getAllItemStorages().get(p) instanceof Bin.Load bin)) {
                    return false;
                }
                loads[i] = bin.onTrain(manager);
            }
        }
        Predicate<Player> valid =
                p -> {
                    if (p.level() != level || p.isSpectator()) {
                        return false;
                    }
                    if (entity != null) {
                        return entity.isAlive()
                                && entity.level() == level
                                && p.distanceToSqr(entity.toGlobalVector(Vec3.atCenterOf(pos), 1))
                                        < TrainConfig.reachSquared();
                    }
                    if (p.distanceToSqr(Vec3.atCenterOf(pos)) >= TrainConfig.reachSquared()) {
                        return false;
                    }
                    for (int i = 0; i < n; i++) {
                        if (!(level.getBlockEntity(Bin.position(body, pos, stock, offset + i))
                                        instanceof Bin.Store store)
                                || store.load != loads[i]) {
                            return false;
                        }
                    }
                    return true;
                };
        server.openMenu(
                new SimpleMenuProvider(
                        (id, inv, p) -> new BinMenu(id, inv, loads, index, divisions, valid),
                        Component.translatable("block.tsutrains.boxcar")),
                buf -> {
                    buf.writeVarInt(n);
                    buf.writeVarInt(index);
                    buf.writeVarInt(divisions);
                    buf.writeVarIntArray(Arrays.stream(loads).mapToInt(h -> h.limit).toArray());
                });
        return true;
    }

    final Bin.Load[] loads;
    private final int focus, visible;
    final SimpleContainer samples;
    final SimpleContainerData counts;
    final Predicate<Player> valid;

    private final String sectionLabel;
    final int divisions;

    BinMenu(int id, Inventory inv, Bin.Load[] loads, int focus, Predicate<Player> valid) {
        this(id, inv, loads, focus, loads.length, valid);
    }

    BinMenu(
            int id,
            Inventory inv,
            Bin.Load[] loads,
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
                Arrays.stream(loads)
                        .mapToInt(h -> h == null ? TrainConfig.bulk() / divisions : h.limit)
                        .toArray());
    }

    private final int[] capacities;

    private BinMenu(
            int id,
            Inventory inv,
            Bin.Load[] loads,
            int focus,
            int divisions,
            Predicate<Player> valid,
            int[] capacities) {
        super(TYPE.get(), id);
        this.capacities = capacities;
        this.divisions = divisions;
        sectionLabel = loads.length < divisions ? Sections.label(focus, divisions) : null;
        if (sectionLabel != null) {
            focus = 0;
        }
        this.loads = loads;
        this.focus = focus;
        this.valid = valid;
        visible = loads.length;
        samples = new SimpleContainer(visible);
        counts = new SimpleContainerData(visible * 2);
        addDataSlots(counts);
        for (int i = 0; i < visible; i++) {
            addSlot(
                    new Slot(samples, i, 119 + (2 * i - visible + 1) * 30, 40) {
                        @Override
                        public boolean mayPlace(ItemStack in) {
                            return false;
                        }

                        @Override
                        public boolean mayPickup(Player p) {
                            return false;
                        }
                    });
        }
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                addSlot(new Slot(inv, 9 + r * 9 + c, 38 + c * 20, 111 + r * 18));
            }
        }
        for (int c = 0; c < 9; c++) {
            addSlot(new Slot(inv, c, 38 + c * 20, 169));
        }
        refresh();
    }

    @Override
    public int amount(int i) {
        return (counts.get(2 * i) & 65535) | (counts.get(2 * i + 1) << 16);
    }

    private void refresh() {
        if (loads[0] == null) {
            return;
        }
        for (int i = 0; i < visible; i++) {
            var item = loads[i].getStackInSlot(0);
            samples.setItem(i, item.copyWithCount(1));
            counts.set(2 * i, item.getCount() & 65535);
            counts.set(2 * i + 1, item.getCount() >>> 16);
        }
    }

    @Override
    public void broadcastChanges() {
        refresh();
        super.broadcastChanges();
    }

    @Override
    public boolean stillValid(Player p) {
        return valid.test(p);
    }

    @Override
    public void clicked(int id, int button, ClickType type, Player p) {
        if (id < 0 || id >= visible) {
            super.clicked(id, button, type, p);
            return;
        }
        if (p.level().isClientSide || !stillValid(p)) {
            return;
        }
        if (type == ClickType.QUICK_MOVE) {
            quickMoveStack(p, id);
            return;
        }
        if (type != ClickType.PICKUP || (button != 0 && button != 1)) {
            return;
        }
        var bin = loads[id];
        var held = getCarried();
        if (held.isEmpty()) {
            setCarried(bin.extractItem(0, button == 1 ? 1 : 64, false));
        } else {
            int amount = button == 1 ? 1 : held.getCount();
            int left = bin.insertItem(0, held.copyWithCount(amount), false).getCount();
            setCarried(held.copyWithCount(held.getCount() - amount + left));
        }
        refresh();
    }

    @Override
    public ItemStack quickMoveStack(Player p, int id) {
        if (p.level().isClientSide || !stillValid(p) || id < 0 || id >= slots.size()) {
            return ItemStack.EMPTY;
        }
        if (id < visible) {
            var bin = loads[id];
            var out = bin.extractItem(0, 64, true);
            int before = out.getCount();
            if (before > 0 && moveItemStackTo(out, visible, slots.size(), true)) {
                bin.extractItem(0, before - out.getCount(), false);
            }
        } else {
            var slot = slots.get(id);
            if (slot.mayPickup(p) && slot.hasItem()) {
                var bin = loads[focus];
                slot.setByPlayer(bin.insertItem(0, slot.getItem(), false));
            }
        }
        refresh();
        return ItemStack.EMPTY;
    }

    @Override
    public int sectionCount() {
        return capacities.length;
    }

    @Override
    public int capacity(int index) {
        return capacities[index];
    }

    @Override
    public String label(int index) {
        return sectionLabel == null ? Integer.toString(index + 1) : sectionLabel;
    }

    @Override
    public int selectedSection() {
        return focus;
    }
}
