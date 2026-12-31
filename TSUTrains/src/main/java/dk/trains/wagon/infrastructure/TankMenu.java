package dk.trains.wagon.infrastructure;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;

import dk.trains.readout.presentation.internal.SectionView;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Arrays;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class TankMenu extends AbstractContainerMenu implements SectionView.Tanks {
    public static final Supplier<MenuType<TankMenu>> TYPE =
            BinMenu.MENUS.register(
                    "tank",
                    () ->
                            IMenuTypeExtension.create(
                                    (id, inv, buf) ->
                                            new TankMenu(
                                                    id,
                                                    inv,
                                                    new IFluidHandler[buf.readVarInt()],
                                                    buf.readVarInt(),
                                                    buf.readVarInt(),
                                                    p -> true,
                                                    buf.readVarIntArray(4))));

    record Update(int menu, int index, FluidStack fluid) implements CustomPacketPayload {
        static final Type<Update> ID =
                new Type<>(ResourceLocation.fromNamespaceAndPath("tsutrains", "tank_contents"));
        static final StreamCodec<RegistryFriendlyByteBuf, Update> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT,
                        Update::menu,
                        ByteBufCodecs.VAR_INT,
                        Update::index,
                        FluidStack.OPTIONAL_STREAM_CODEC,
                        Update::fluid,
                        Update::new);

        @Override
        public Type<Update> type() {
            return ID;
        }
    }

    static void init(IEventBus bus) {
        bus.addListener(
                (RegisterPayloadHandlersEvent e) ->
                        e.registrar("2")
                                .playToClient(
                                        Update.ID,
                                        Update.CODEC,
                                        (msg, ctx) -> {
                                            if (ctx.player().containerMenu instanceof TankMenu menu
                                                    && menu.containerId == msg.menu()
                                                    && msg.index() >= 0
                                                    && msg.index() < menu.contents.length) {
                                                menu.updateFluid(msg.index(), msg.fluid());
                                            }
                                        }));
    }

    static boolean open(
            Player player,
            BlockState body,
            BlockPos pos,
            AbstractContraptionEntity entity,
            Stock stock) {
        var level = player.level();
        if (level.isClientSide) {
            return true;
        }
        if (!(player instanceof ServerPlayer server) || player.isSpectator()) {
            return false;
        }
        int divisions = Cargo.vessels(stock);
        int index = (Engine.cell(body) % Layout.AREA / Layout.WIDTH) / (Layout.LENGTH / divisions);
        boolean single = Sections.single(player.level(), body, pos, entity);
        int n = single ? 1 : divisions, offset = single ? index : 0;
        var handlers = new IFluidHandler[n];
        var back = body.getValue(Engine.BACK);
        var axis = Engine.origin(body, pos).relative(back.getClockWise(), Layout.CENTER).above(1);
        for (int i = 0; i < n; i++) {
            var location =
                    axis.relative(
                            back, Cargo.tankRow(stock, (offset + i) * Layout.LENGTH / divisions));
            if (entity == null) {
                if (!(level.getBlockEntity(location) instanceof Vessel.Tank tank)) {
                    return false;
                }
                handlers[i] = tank.getTankInventory();
            } else {
                var mounted = CargoRoute.vessel(entity.getContraption().getStorage(), location);
                if (mounted.getTanks() != 1) {
                    return false;
                }
                handlers[i] = mounted;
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
                        var location =
                                axis.relative(
                                        back,
                                        Cargo.tankRow(
                                                stock, (offset + i) * Layout.LENGTH / divisions));
                        if (!(level.getBlockEntity(location) instanceof Vessel.Tank tank)
                                || tank.getTankInventory() != handlers[i]) {
                            return false;
                        }
                    }
                    return true;
                };
        server.openMenu(
                new SimpleMenuProvider(
                        (id, inv, p) -> new TankMenu(id, inv, handlers, index, divisions, valid),
                        Component.translatable("block.tsutrains.tanker")),
                buf -> {
                    buf.writeVarInt(n);
                    buf.writeVarInt(index);
                    buf.writeVarInt(divisions);
                    buf.writeVarIntArray(
                            Arrays.stream(handlers).mapToInt(h -> h.getTankCapacity(0)).toArray());
                });
        return true;
    }

    private final FluidStack[] contents;
    private final DataSlot selected = DataSlot.standalone();
    private final IFluidHandler[] handlers;
    private final Player player;
    private final Predicate<Player> valid;
    private final SimpleContainer vessels = new SimpleContainer(2);

    private final String sectionLabel;
    final int divisions;

    TankMenu(int id, Inventory inv, IFluidHandler[] handlers, int focus, Predicate<Player> valid) {
        this(id, inv, handlers, focus, handlers.length, valid);
    }

    TankMenu(
            int id,
            Inventory inv,
            IFluidHandler[] handlers,
            int focus,
            int divisions,
            Predicate<Player> valid) {
        this(
                id,
                inv,
                handlers,
                focus,
                divisions,
                valid,
                Arrays.stream(handlers)
                        .mapToInt(
                                h ->
                                        h == null
                                                ? TrainConfig.fluid() / divisions
                                                : h.getTankCapacity(0))
                        .toArray());
    }

    private final int[] capacities;

    private TankMenu(
            int id,
            Inventory inv,
            IFluidHandler[] handlers,
            int focus,
            int divisions,
            Predicate<Player> valid,
            int[] capacities) {
        super(TYPE.get(), id);
        this.capacities = capacities;
        this.divisions = divisions;
        sectionLabel = handlers.length < divisions ? Sections.label(focus, divisions) : null;
        if (sectionLabel != null) {
            focus = 0;
        }
        this.player = inv.player;
        this.handlers = handlers;
        this.valid = valid;
        contents = new FluidStack[handlers.length];
        Arrays.fill(contents, FluidStack.EMPTY);
        selected.set(focus);
        addDataSlot(selected);
        for (int i = 0; i < 2; i++) {
            addSlot(
                    new Slot(vessels, i, i == 0 ? 58 : 180, 89) {
                        @Override
                        public int getMaxStackSize() {
                            return 1;
                        }

                        @Override
                        public boolean mayPlace(ItemStack in) {
                            return isTank(in)
                                    || FluidUtil.getFluidHandler(in.copyWithCount(1)).isPresent();
                        }
                    });
        }
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) {
                addSlot(new Slot(inv, 9 + r * 9 + c, 38 + c * 20, 133 + r * 18));
            }
        }
        for (int c = 0; c < 9; c++) {
            addSlot(new Slot(inv, c, 38 + c * 20, 191));
        }
    }

    @Override
    public boolean stillValid(Player p) {
        return valid.test(p);
    }

    @Override
    public boolean clickMenuButton(Player p, int id) {
        if (id < 0 || id >= handlers.length || !stillValid(p)) {
            return false;
        }
        selected.set(id);
        return true;
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (!(player instanceof ServerPlayer server)) {
            return;
        }
        for (int i = 0; i < handlers.length; i++) {
            var fluid = handlers[i].getFluidInTank(0);
            if (!FluidStack.matches(contents[i], fluid)) {
                contents[i] = fluid.copy();
                PacketDistributor.sendToPlayer(server, new Update(containerId, i, contents[i]));
            }
        }
    }

    private static boolean isTank(ItemStack in) {
        return in.is(AllBlocks.FLUID_TANK.asItem());
    }

    // Create's block item stores its fluid in block entity data, not an item capability.
    private void transfer(int slot) {
        var in = vessels.getItem(slot);
        if (in.isEmpty()
                || in.getCount() != 1
                || player.level().isClientSide
                || !stillValid(player)) {
            return;
        }
        var tank = handlers[selected.get()];
        if (isTank(in) && FluidUtil.getFluidHandler(in).isEmpty()) {
            var tag = in.getOrDefault(DataComponents.BLOCK_ENTITY_DATA, CustomData.EMPTY).copyTag();
            var portable = new FluidTank(FluidTankBlockEntity.getCapacityMultiplier());
            var current =
                    FluidStack.parseOptional(
                            player.registryAccess(), tag.getCompound("TankContent"));
            if (tag.contains("TankContent")
                    && current.isEmpty()
                    && !tag.getCompound("TankContent").isEmpty()) {
                return;
            }
            if (current.getAmount() > portable.getCapacity()) {
                return;
            }
            portable.setFluid(current);
            var moved =
                    slot == 0
                            ? FluidUtil.tryFluidTransfer(portable, tank, Integer.MAX_VALUE, true)
                            : FluidUtil.tryFluidTransfer(tank, portable, Integer.MAX_VALUE, true);
            if (moved.isEmpty()) {
                return;
            }
            var result = in.copy();
            if (portable.isEmpty()) {
                tag.remove("TankContent");
            } else {
                tag.put("TankContent", portable.getFluid().save(player.registryAccess()));
            }
            if (tag.isEmpty() || tag.size() == 1 && tag.contains("id")) {
                result.remove(DataComponents.BLOCK_ENTITY_DATA);
            } else {
                tag.putString("id", "create:fluid_tank");
                result.set(DataComponents.BLOCK_ENTITY_DATA, CustomData.of(tag));
            }
            vessels.setItem(slot, result);
        } else {
            var result =
                    slot == 0
                            ? FluidUtil.tryFillContainer(in, tank, Integer.MAX_VALUE, player, true)
                            : FluidUtil.tryEmptyContainer(
                                    in, tank, Integer.MAX_VALUE, player, true);
            if (result.isSuccess()) {
                vessels.setItem(slot, result.getResult());
            }
        }
    }

    @Override
    public void clicked(int id, int button, ClickType type, Player p) {
        var left = vessels.getItem(0).copy();
        var right = vessels.getItem(1).copy();
        super.clicked(id, button, type, p);
        if (!ItemStack.matches(left, vessels.getItem(0))) {
            transfer(0);
        }
        if (!ItemStack.matches(right, vessels.getItem(1))) {
            transfer(1);
        }
    }

    @Override
    public ItemStack quickMoveStack(Player p, int id) {
        if (id < 0 || id >= slots.size()) {
            return ItemStack.EMPTY;
        }
        var slot = slots.get(id);
        if (!slot.mayPickup(p) || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        var item = slot.getItem();
        if (id < 2) {
            if (moveItemStackTo(item, 2, slots.size(), true)) {
                slot.setChanged();
            }
        } else {
            boolean full =
                    isTank(item)
                            ? item.getOrDefault(DataComponents.BLOCK_ENTITY_DATA, CustomData.EMPTY)
                                    .copyTag()
                                    .contains("TankContent")
                            : FluidUtil.getFluidContained(item).isPresent();
            int target = full ? 1 : 0;
            if (!slots.get(target).hasItem() && slots.get(target).mayPlace(item)) {
                slots.get(target).setByPlayer(slot.remove(1));
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public void removed(Player p) {
        super.removed(p);
        if (!p.level().isClientSide) {
            clearContainer(p, vessels);
        }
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
        return selected.get();
    }

    @Override
    public FluidStack fluid(int index) {
        return contents[index];
    }

    void updateFluid(int index, FluidStack fluid) {
        contents[index] = fluid.copy();
    }
}
