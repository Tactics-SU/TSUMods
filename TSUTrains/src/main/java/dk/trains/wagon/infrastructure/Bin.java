package dk.trains.wagon.infrastructure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.simibubi.create.api.contraption.storage.SyncedMountedStorage;
import com.simibubi.create.api.contraption.storage.item.MountedItemStorage;
import com.simibubi.create.api.contraption.storage.item.MountedItemStorageType;
import com.simibubi.create.api.registry.CreateRegistries;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.MountedStorageManager;
import com.simibubi.create.content.contraptions.minecart.TrainCargoManager;

import dk.trains.wagon.domain.Capacity;
import dk.trains.wagon.infrastructure.mixin.CargoChange;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class Bin extends Block implements EntityBlock {
    static final int TOTAL = 102400;
    public static final IntegerProperty COUNT = IntegerProperty.create("bins", 1, 4);
    static final DeferredRegister<MountedItemStorageType<?>> TYPES =
            DeferredRegister.create(CreateRegistries.MOUNTED_ITEM_STORAGE_TYPE, "tsutrains");
    static final Supplier<Type> TYPE = TYPES.register("bulk", Type::new);

    Bin(Properties properties) {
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
                .relative(back, index * Layout.LENGTH / stock.bins() + 2)
                .above();
    }

    static boolean loaded(BlockGetter level, BlockState body, BlockPos pos, Stock stock) {
        for (int i = 0; i < stock.bins(); i++) {
            if (!(level.getBlockEntity(position(body, pos, stock, i)) instanceof Store store)
                    || store.getBlockState().getValue(COUNT) != stock.bins()
                    || !store.load.stack.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    public static final class Store extends BlockEntity {
        final Load load;

        public ItemStack displayedStack() {
            return load.getStackInSlot(0).copy();
        }

        Store(BlockPos pos, BlockState state) {
            super(Trains.STORE.get(), pos, state);
            load = new Load(TrainConfig.bulk() / state.getValue(COUNT), ItemStack.EMPTY, 0);
            load.changed =
                    () -> {
                        setChanged();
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
            return saveWithoutMetadata(lookup);
        }

        @Override
        public ClientboundBlockEntityDataPacket getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
            super.saveAdditional(tag, lookup);
            if (!load.stack.isEmpty()) {
                tag.put("Sample", load.stack.copyWithCount(1).save(lookup));
                tag.putInt("Amount", load.stack.getCount());
            }
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider lookup) {
            super.loadAdditional(tag, lookup);
            load.stack =
                    ItemStack.parseOptional(lookup, tag.getCompound("Sample"))
                            .copyWithCount(tag.getInt("Amount"));
        }
    }

    static final class Type extends MountedItemStorageType<Load> {
        Type() {
            super(Load.CODEC);
        }

        @Override
        public Load mount(Level level, BlockState state, BlockPos pos, BlockEntity be) {
            if (!(be instanceof Store store)) {
                return null;
            }
            return new Load(store.load.limit, store.load.stack, store.load.stack.getCount());
        }
    }

    // Only a count-one sample crosses the vanilla item codec. The quantity is an int.
    public static final class Load extends MountedItemStorage implements SyncedMountedStorage {
        private boolean dirty;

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
                store.load.stack = stack.copy();
            }
        }

        static final MapCodec<Load> CODEC =
                RecordCodecBuilder.mapCodec(
                        i ->
                                i.group(
                                                Codec.intRange(1, TrainConfig.MAX_BULK)
                                                        .fieldOf("limit")
                                                        .forGetter(l -> l.limit),
                                                ItemStack.OPTIONAL_CODEC
                                                        .fieldOf("sample")
                                                        .forGetter(l -> l.stack.copyWithCount(1)),
                                                Codec.intRange(0, TrainConfig.MAX_BULK)
                                                        .fieldOf("quantity")
                                                        .forGetter(l -> l.stack.getCount()))
                                        .apply(i, Load::new));
        int limit;
        private ItemStack stack;
        private Runnable changed = () -> {};

        Load(int limit, ItemStack sample, int quantity) {
            super(TYPE.get());
            this.limit = limit;
            stack = sample.copyWithCount(quantity);
        }

        Load onTrain(MountedStorageManager manager) {
            if (manager instanceof TrainCargoManager train) {
                changed = ((CargoChange) train)::tsu$changeDetected;
            }
            return this;
        }

        @Override
        public void unmount(Level level, BlockState state, BlockPos pos, BlockEntity be) {
            if (be instanceof Store store) {
                store.load.restore(stack);
            }
        }

        @Override
        public int getSlots() {
            return 1;
        }

        @Override
        public int getSlotLimit(int slot) {
            return limit;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return stack;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack in) {
            return slot == 0
                    && !in.isEmpty()
                    && (stack.isEmpty() || ItemStack.isSameItemSameComponents(stack, in));
        }

        @Override
        public void setStackInSlot(int slot, ItemStack value) {
            if (slot != 0
                    || value.getCount() > limit
                            && (value.getCount() > stack.getCount()
                                    || !ItemStack.isSameItemSameComponents(stack, value))) {
                throw new IllegalArgumentException("Invalid bulk stack");
            }
            restore(value);
        }

        private void restore(ItemStack value) {
            stack = value.copy();
            dirty = true;
            changed.run();
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack in, boolean simulate) {
            if (!isItemValid(slot, in)) {
                return in;
            }
            int amount = Capacity.intake(limit, stack.getCount(), in.getCount());
            if (amount <= 0) {
                return in;
            }
            if (!simulate) {
                setStackInSlot(0, in.copyWithCount(stack.getCount() + amount));
            }
            return in.copyWithCount(in.getCount() - amount);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (slot != 0 || amount <= 0 || stack.isEmpty()) {
                return ItemStack.EMPTY;
            }
            var out =
                    stack.copyWithCount(
                            Math.min(stack.getCount(), Math.min(amount, stack.getMaxStackSize())));
            if (!simulate) {
                setStackInSlot(0, stack.copyWithCount(stack.getCount() - out.getCount()));
            }
            return out;
        }
    }
}
