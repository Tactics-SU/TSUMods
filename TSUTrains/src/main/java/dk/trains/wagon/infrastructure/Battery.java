package dk.trains.wagon.infrastructure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.simibubi.create.api.contraption.storage.SyncedMountedStorage;
import com.simibubi.create.api.contraption.storage.item.MountedItemStorage;
import com.simibubi.create.api.contraption.storage.item.MountedItemStorageType;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.MountedStorageManager;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.minecart.TrainCargoManager;

import dk.trains.wagon.domain.Capacity;
import dk.trains.wagon.infrastructure.mixin.CargoChange;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.neoforge.energy.IEnergyStorage;

import java.util.function.Supplier;

public final class Battery extends Block implements EntityBlock {
    // One NEOMY Elite Energy Cube per quarter (64,000,000 J / 2.5 J per FE).
    static final int QUARTER = 25_600_000;
    static final int TOTAL = 4 * QUARTER;
    static final IntegerProperty COUNT = IntegerProperty.create("cells", 1, 4);
    static final Supplier<Type> TYPE = Bin.TYPES.register("battery", Type::new);

    static void init() {} // Register before the registry event.

    static Block port() {
        return BuiltInRegistries.BLOCK.get(
                ResourceLocation.parse("createaddition:portable_energy_interface"));
    }

    Battery(Properties properties) {
        super(properties);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(COUNT);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Store(pos, state);
    }

    public static BlockPos position(BlockState body, BlockPos pos, Stock stock, int index) {
        Direction back = body.getValue(Engine.BACK);
        return Engine.origin(body, pos)
                .relative(back.getClockWise(), Layout.CENTER)
                .relative(back, index * Layout.LENGTH / stock.cells() + 2)
                .above();
    }

    static boolean loaded(BlockGetter level, BlockState body, BlockPos pos, Stock stock) {
        for (int i = 0; i < stock.cells(); i++) {
            if (!(level.getBlockEntity(position(body, pos, stock, i)) instanceof Store store)
                    || store.getBlockState().getValue(COUNT) != stock.cells()
                    || store.energy != 0) {
                return true;
            }
        }
        return false;
    }

    static boolean inspect(
            Player player,
            BlockState state,
            BlockPos pos,
            AbstractContraptionEntity entity,
            Stock stock) {
        if (player.level().isClientSide) {
            return true;
        }
        var text = Component.translatable("message.tsutrains.charge").append("  ");
        boolean single = Sections.single(player.level(), state, pos, entity);
        int first =
                single
                        ? (Engine.cell(state) % Layout.AREA / Layout.WIDTH)
                                / (Layout.LENGTH / stock.cells())
                        : 0;
        for (int i = first; i < (single ? first + 1 : stock.cells()); i++) {
            var p = position(state, pos, stock, i);
            int value;
            if (entity == null) {
                if (!(player.level().getBlockEntity(p) instanceof Store store)) {
                    return false;
                }
                value = store.energy;
            } else {
                if (!(entity.getContraption().getStorage().getAllItemStorages().get(p)
                        instanceof Load load)) {
                    return false;
                }
                value = load.energy;
            }
            if (i > first) {
                text.append("  |  ");
            }
            text.append(
                    (single ? Sections.label(i, stock.cells()) : Integer.toString(i + 1))
                            + " · "
                            + value
                            + " FE");
        }
        player.displayClientMessage(text, true);
        return true;
    }

    public static boolean ours(MovementContext ctx) {
        var panel = ctx.contraption.getBlocks().get(ctx.localPos.below(2));
        return panel != null && panel.state().getBlock() instanceof Engine e && e.stock.battery();
    }

    // Only the moving socket of our car may select a cell. Unrelated PEIs retain their own manager.
    public static IEnergyStorage route(Contraption train, Supplier<IEnergyStorage> fallback) {
        if (!CargoRoute.CONNECTING.isBound()) {
            return fallback.get();
        }
        var ctx = CargoRoute.CONNECTING.get();
        var ref = ctx.localPos.below(2);
        var panel = train.getBlocks().get(ref);
        if (ctx.contraption != train
                || panel == null
                || !(panel.state().getBlock() instanceof Engine e)
                || !e.stock.battery()) {
            return fallback.get();
        }
        int row = Engine.cell(panel.state()) % Layout.AREA / Layout.WIDTH;
        if (!Cargo.rows().contains(row)) {
            return null;
        }
        var target = position(panel.state(), ref, e.stock, row / (Layout.LENGTH / e.stock.cells()));
        var manager = train.getStorage();
        var cell = train.getBlocks().get(target);
        if (cell == null
                || !cell.state().is(Trains.CELL.get())
                || cell.state().getValue(COUNT) != e.stock.cells()
                || !(manager.getAllItemStorages().get(target) instanceof Load load)) {
            return null;
        }
        load.limit = TrainConfig.energy() / e.stock.cells();
        load.manager = manager;
        // An external cable can retain the station capability across departure. Never let
        // a stale handler feed the previous car once this movement context has disconnected.
        var dock = ctx.data.get("WorkingPos");
        return new IEnergyStorage() {
            private boolean connected() {
                return dock != null
                        && dock.equals(ctx.data.get("WorkingPos"))
                        && train.entity != null
                        && train.entity.isAlive()
                        && ctx.motion.lengthSqr() <= .0625;
            }

            public int receiveEnergy(int amount, boolean simulate) {
                return connected() ? load.receiveEnergy(amount, simulate) : 0;
            }

            public int extractEnergy(int amount, boolean simulate) {
                return connected() ? load.extractEnergy(amount, simulate) : 0;
            }

            public int getEnergyStored() {
                return load.getEnergyStored();
            }

            public int getMaxEnergyStored() {
                return load.getMaxEnergyStored();
            }

            public boolean canReceive() {
                return connected();
            }

            public boolean canExtract() {
                return connected();
            }
        };
    }

    public static final class Store extends BlockEntity {
        private int energy;

        public int storedEnergy() {
            return energy;
        }

        final int installed;

        Store(BlockPos pos, BlockState state) {
            super(Trains.BATTERY.get(), pos, state);
            installed = TrainConfig.energy() / state.getValue(COUNT);
        }

        public int capacity() {
            return installed;
        }

        void set(int value) {
            energy = Math.clamp(value, 0, capacity());
            setChanged();
            if (level != null && !level.isClientSide) {
                level.sendBlockUpdated(
                        worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider lookup) {
            return saveWithoutMetadata(lookup);
        }

        @Override
        public ClientboundBlockEntityDataPacket getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
            super.saveAdditional(tag, lookup);
            tag.putInt("Energy", energy);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
            super.loadAdditional(tag, lookup);
            energy = Math.clamp(tag.getInt("Energy"), 0, TrainConfig.MAX_ENERGY);
        }
    }

    static final class Type extends MountedItemStorageType<Load> {
        Type() {
            super(Load.CODEC);
        }

        @Override
        public Load mount(Level level, BlockState state, BlockPos pos, BlockEntity be) {
            return be instanceof Store store ? new Load(store.capacity(), store.energy) : null;
        }
    }

    // Create serializes and synchronizes mounted storage by local position. Zero item slots
    // keep the cells out of item transfer and the energy out of the addon's shared FE pool.
    static final class Load extends MountedItemStorage
            implements IEnergyStorage, SyncedMountedStorage {
        static final MapCodec<Load> CODEC =
                RecordCodecBuilder.mapCodec(
                        i ->
                                i.group(
                                                Codec.intRange(1, TrainConfig.MAX_ENERGY)
                                                        .fieldOf("capacity")
                                                        .forGetter(l -> l.limit),
                                                Codec.intRange(0, TrainConfig.MAX_ENERGY)
                                                        .fieldOf("energy")
                                                        .forGetter(l -> l.energy))
                                        .apply(i, Load::new));
        int limit;
        private int energy;
        private boolean dirty;
        private MountedStorageManager manager;

        Load(int capacity, int value) {
            super(TYPE.get());
            limit = capacity;
            energy = Math.clamp(value, 0, TrainConfig.MAX_ENERGY);
        }

        @Override
        public boolean isDirty() {
            return dirty;
        }

        @Override
        public void markClean() {
            dirty = false;
        }

        @Override
        public void afterSync(Contraption train, BlockPos pos) {
            if (train.getBlockEntityClientSide(pos) instanceof Store store) {
                store.energy = energy;
            }
        }

        @Override
        public void unmount(Level level, BlockState state, BlockPos pos, BlockEntity be) {
            if (be instanceof Store store) {
                store.energy = energy;
                store.setChanged();
            }
        }

        private void change(int delta) {
            energy += delta;
            dirty = true;
            if (manager instanceof TrainCargoManager train) {
                ((CargoChange) train).tsu$changeDetected();
            }
        }

        @Override
        public int receiveEnergy(int requested, boolean simulate) {
            int amount = Capacity.intake(limit, energy, TrainConfig.transfer(requested));
            if (!simulate && amount > 0) {
                change(amount);
            }
            return amount;
        }

        @Override
        public int extractEnergy(int requested, boolean simulate) {
            int amount = Math.clamp(TrainConfig.transfer(requested), 0, energy);
            if (!simulate && amount > 0) {
                change(-amount);
            }
            return amount;
        }

        @Override
        public boolean canReceive() {
            return true;
        }

        @Override
        public boolean canExtract() {
            return true;
        }

        @Override
        public int getEnergyStored() {
            return energy;
        }

        @Override
        public int getMaxEnergyStored() {
            return limit;
        }

        @Override
        public int getSlots() {
            return 0;
        }

        @Override
        public int getSlotLimit(int slot) {
            return 0;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack in) {
            return false;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public void setStackInSlot(int slot, ItemStack value) {
            throw new IndexOutOfBoundsException(slot);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack in, boolean simulate) {
            return in;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return ItemStack.EMPTY;
        }
    }
}
