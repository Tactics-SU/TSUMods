package dk.trains.wagon.infrastructure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.simibubi.create.api.contraption.storage.SyncedMountedStorage;
import com.simibubi.create.api.contraption.storage.item.MountedItemStorage;
import com.simibubi.create.api.contraption.storage.item.MountedItemStorageType;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.MountedStorageManager;
import com.simibubi.create.content.contraptions.minecart.TrainCargoManager;

import dk.trains.wagon.domain.Capacity;
import dk.trains.wagon.domain.Occupancy;
import dk.trains.wagon.infrastructure.mixin.CargoChange;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public final class Goods extends Block implements EntityBlock {
    static final int GROUP = 27, QUARTER = 8 * GROUP, TOTAL = 4 * QUARTER;
    static final Supplier<Type> TYPE = Bin.TYPES.register("goods", Type::new);

    static void init() {}

    Goods(Properties properties) {
        super(properties);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(Bin.COUNT);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Store(pos, state);
    }

    static boolean loaded(BlockGetter level, BlockState body, BlockPos pos, Stock stock) {
        for (int i = 0; i < stock.bins(); i++) {
            if (!(level.getBlockEntity(Bin.position(body, pos, stock, i)) instanceof Store store)
                    || store.getBlockState().getValue(Bin.COUNT) != stock.bins()
                    || store.load.groups() != 0) {
                return true;
            }
        }
        return false;
    }

    public static final class Store extends BlockEntity {
        final Load load;
        private int visible;

        public int visibleGroups() {
            return visible;
        }

        Store(BlockPos pos, BlockState state) {
            super(Trains.GOODS.get(), pos, state);
            load =
                    new Load(
                            TrainConfig.slots() / state.getValue(Bin.COUNT),
                            List.of(),
                            32 / state.getValue(Bin.COUNT));
            load.changed =
                    () -> {
                        setChanged();
                        int groups = load.groups();
                        if (visible == groups) {
                            return;
                        }
                        visible = groups;
                        if (level != null && !level.isClientSide) {
                            level.sendBlockUpdated(
                                    worldPosition,
                                    getBlockState(),
                                    getBlockState(),
                                    Block.UPDATE_CLIENTS);
                        }
                    };
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider lookup) {
            var tag = new CompoundTag();
            tag.putInt("Groups", visible);
            return tag;
        }

        @Override
        public ClientboundBlockEntityDataPacket getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
            super.saveAdditional(tag, lookup);
            tag.put("Cargo", load.slots.serializeNBT(lookup));
            tag.putInt("Groups", visible);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
            super.loadAdditional(tag, lookup);
            if (tag.contains("Cargo")) {
                load.restore(lookup, tag.getCompound("Cargo"));
                visible = load.groups();
            } else {
                visible = tag.getInt("Groups");
            }
        }
    }

    static final class Type extends MountedItemStorageType<Load> {
        Type() {
            super(Load.CODEC);
        }

        @Override
        public Load mount(Level level, BlockState state, BlockPos pos, BlockEntity be) {
            return be instanceof Store store
                    ? new Load(store.load.getSlots(), store.load.contents(), store.load.maxGroups)
                    : null;
        }
    }

    record Entry(int slot, ItemStack stack) {
        static final Codec<Entry> CODEC =
                RecordCodecBuilder.create(
                        i ->
                                i.group(
                                                Codec.intRange(0, TrainConfig.MAX_SLOTS - 1)
                                                        .fieldOf("slot")
                                                        .forGetter(Entry::slot),
                                                ItemStack.CODEC
                                                        .fieldOf("stack")
                                                        .forGetter(Entry::stack))
                                        .apply(i, Entry::new));
    }

    public static final class Load extends MountedItemStorage implements SyncedMountedStorage {
        static final MapCodec<Load> CODEC =
                RecordCodecBuilder.mapCodec(
                        i ->
                                i.group(
                                                Codec.intRange(1, TrainConfig.MAX_SLOTS)
                                                        .fieldOf("size")
                                                        .forGetter(Load::getSlots),
                                                Entry.CODEC
                                                        .listOf()
                                                        .fieldOf("items")
                                                        .forGetter(Load::contents),
                                                Codec.intRange(0, 32)
                                                        .optionalFieldOf("max_groups", 0)
                                                        .forGetter(l -> l.maxGroups))
                                        .apply(i, Load::new));
        final ItemStackHandler slots;
        Runnable changed = () -> {};
        boolean dirty;
        private int lastSentGroups;
        private Occupancy usage;
        private boolean restoring;
        final int maxGroups, limit;

        Load(int size, List<Entry> items) {
            this(size, items, 0);
        }

        Load(int size, List<Entry> items, int groups) {
            super(TYPE.get());
            maxGroups = groups == 0 ? Math.clamp(size / GROUP, 1, 32) : groups;
            limit = TrainConfig.slots() * maxGroups / 32;
            slots =
                    new ItemStackHandler(Math.max(size, limit)) {
                        @Override
                        protected void onContentsChanged(int slot) {
                            touch(slot);
                        }
                    };
            for (var entry : items) {
                slots.setStackInSlot(entry.slot(), entry.stack().copy());
            }
            resize();
            markClean();
        }

        void restore(HolderLookup.Provider lookup, CompoundTag data) {
            restoring = true;
            try {
                slots.deserializeNBT(lookup, data);
                resize();
            } finally {
                restoring = false;
                usage = null;
            }
        }

        // Keep overflow stacks accessible. A sparse old inventory must not consume extra slots.
        private void resize() {
            if (getSlots() == limit) {
                return;
            }
            var entries = contents();
            slots.setSize(Math.max(limit, entries.size()));
            int free = 0;
            for (var entry : entries) {
                if (entry.slot() < getSlots()) {
                    slots.setStackInSlot(entry.slot(), entry.stack());
                } else {
                    while (!slots.getStackInSlot(free).isEmpty()) {
                        free++;
                    }
                    slots.setStackInSlot(free++, entry.stack());
                }
            }
        }

        boolean accepts(int slot) {
            if (slot < 0 || slot >= getSlots()) {
                return false;
            }
            if (getSlots() <= limit) {
                return true;
            }
            return Capacity.acceptsSlot(
                    limit, usage().occupied(), slot, getStackInSlot(slot).isEmpty());
        }

        List<Entry> contents() {
            var out = new ArrayList<Entry>();
            for (int i = 0; i < getSlots(); i++) {
                if (!getStackInSlot(i).isEmpty()) {
                    out.add(new Entry(i, getStackInSlot(i)));
                }
            }
            return out;
        }

        private Occupancy usage() {
            if (usage == null || usage.slots() != getSlots()) {
                usage = new Occupancy(getSlots());
                for (int i = 0; i < getSlots(); i++) {
                    update(i);
                }
            }
            return usage;
        }

        private void update(int slot) {
            var stack = getStackInSlot(slot);
            usage.update(slot, stack.getCount(), Math.min(64, stack.getMaxStackSize()));
        }

        public int groups() {
            return usage().groups(limit, maxGroups);
        }

        void touch(int slot) {
            if (restoring) {
                return;
            }
            if (usage != null && usage.slots() == getSlots()) {
                update(slot);
            }
            notifyChange();
        }

        private void notifyChange() {
            dirty = true;
            changed.run();
        }

        Load onTrain(MountedStorageManager manager) {
            if (manager instanceof TrainCargoManager train) {
                changed = ((CargoChange) train)::tsu$changeDetected;
            }
            return this;
        }

        @Override
        public boolean isDirty() {
            return dirty && groups() != lastSentGroups;
        }

        @Override
        public void markClean() {
            dirty = false;
            lastSentGroups = groups();
        }

        @Override
        public void afterSync(Contraption train, BlockPos pos) {
            if (train.getBlockEntityClientSide(pos) instanceof Store store) {
                store.visible = groups();
            }
        }

        @Override
        public void unmount(Level level, BlockState state, BlockPos pos, BlockEntity be) {
            if (be instanceof Store store) {
                store.load.restore(
                        level.registryAccess(), slots.serializeNBT(level.registryAccess()));
                store.load.notifyChange();
            }
        }

        @Override
        public int getSlots() {
            return slots.getSlots();
        }

        @Override
        public int getSlotLimit(int slot) {
            return slots.getSlotLimit(slot);
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slots.getStackInSlot(slot);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack in) {
            return accepts(slot) && slots.isItemValid(slot, in);
        }

        @Override
        public void setStackInSlot(int slot, ItemStack value) {
            slots.setStackInSlot(slot, value.copy());
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack in, boolean simulate) {
            return accepts(slot) ? slots.insertItem(slot, in, simulate) : in;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slots.extractItem(slot, amount, simulate);
        }
    }
}
