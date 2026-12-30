package dk.trains;

import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.simibubi.create.api.contraption.storage.item.*;
import com.simibubi.create.content.contraptions.MountedStorageManager;
import com.simibubi.create.content.contraptions.minecart.TrainCargoManager;
import dk.trains.mixin.CargoChange;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.neoforged.neoforge.items.ItemStackHandler;
import java.util.*;

final class Goods extends Block implements EntityBlock {
    static final int GROUP=27, QUARTER=8*GROUP, TOTAL=4*QUARTER;
    static final java.util.function.Supplier<Type> TYPE=Bin.TYPES.register("goods",Type::new);
    static void init() {}
    Goods(Properties properties){super(properties);}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(Bin.COUNT);}
    @Override protected RenderShape getRenderShape(BlockState state){return RenderShape.INVISIBLE;}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new Store(pos,state);}
    static boolean loaded(BlockGetter level,BlockState body,BlockPos pos,Stock stock){
        for(int i=0;i<stock.bins();i++)
            if(!(level.getBlockEntity(Bin.position(body,pos,stock,i)) instanceof Store store)
                    || store.load.getSlots()!=TOTAL/stock.bins() || store.load.groups()!=0) return true;
        return false;
    }

    static final class Store extends BlockEntity {
        final Load load;
        int visible;
        Store(BlockPos pos,BlockState state){
            super(Trains.GOODS.get(),pos,state);
            load=new Load(TOTAL/state.getValue(Bin.COUNT),List.of());
            load.changed=()->{
                setChanged();
                int groups=load.groups();
                if(visible==groups)return;
                visible=groups;
                if(level!=null&&!level.isClientSide)
                    level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),Block.UPDATE_CLIENTS);
            };
        }
        @Override public CompoundTag getUpdateTag(HolderLookup.Provider lookup){
            var tag=new CompoundTag();tag.putInt("Groups",visible);return tag;
        }
        @Override public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket(){
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider lookup){
            super.saveAdditional(tag,lookup);
            tag.put("Cargo",load.slots.serializeNBT(lookup));
            tag.putInt("Groups",visible);
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider lookup){
            super.loadAdditional(tag,lookup);
            if(tag.contains("Cargo")){
                load.slots.deserializeNBT(lookup,tag.getCompound("Cargo"));
                visible=load.groups();
            }else visible=tag.getInt("Groups");
        }
    }

    static final class Type extends MountedItemStorageType<Load>{
        Type(){super(Load.CODEC);}
        @Override public Load mount(Level level,BlockState state,BlockPos pos,BlockEntity be){
            return be instanceof Store store?new Load(store.load.getSlots(),store.load.contents()):null;
        }
    }
    record Entry(int slot,ItemStack stack){
        static final Codec<Entry> CODEC=RecordCodecBuilder.create(i->i.group(
                Codec.intRange(0,TOTAL-1).fieldOf("slot").forGetter(Entry::slot),
                ItemStack.CODEC.fieldOf("stack").forGetter(Entry::stack)).apply(i,Entry::new));
    }
    static final class Load extends MountedItemStorage implements com.simibubi.create.api.contraption.storage.SyncedMountedStorage {
        static final MapCodec<Load> CODEC=RecordCodecBuilder.mapCodec(i->i.group(
                Codec.intRange(QUARTER,TOTAL).fieldOf("size").forGetter(Load::getSlots),
                Entry.CODEC.listOf().fieldOf("items").forGetter(Load::contents)).apply(i,Load::new));
        final ItemStackHandler slots;
        Runnable changed=()->{};
        boolean dirty;
        Load(int size,List<Entry> items){
            super(TYPE.get());
            slots=new ItemStackHandler(size){
                @Override protected void onContentsChanged(int slot){touch();}
            };
            for(var entry:items) slots.setStackInSlot(entry.slot(),entry.stack().copy());
            dirty=false;
        }
        List<Entry> contents(){
            var out=new ArrayList<Entry>();
            for(int i=0;i<getSlots();i++)if(!getStackInSlot(i).isEmpty())out.add(new Entry(i,getStackInSlot(i)));
            return out;
        }
        int groups(){
            double used=0;
            for(int i=0;i<getSlots();i++){
                var stack=getStackInSlot(i);
                if(!stack.isEmpty())used+=(double)stack.getCount()/Math.min(64,stack.getMaxStackSize());
            }
            return Math.min(getSlots()/GROUP,(int)Math.ceil(used/GROUP-1e-10));
        }
        void touch(){dirty=true;changed.run();}
        Load onTrain(MountedStorageManager manager){
            if(manager instanceof TrainCargoManager train)changed=((CargoChange)train)::tsu$changeDetected;
            return this;
        }
        @Override public boolean isDirty(){return dirty;}
        @Override public void markClean(){dirty=false;}
        @Override public void afterSync(com.simibubi.create.content.contraptions.Contraption train,BlockPos pos){
            if(train.getBlockEntityClientSide(pos) instanceof Store store)store.visible=groups();
        }
        @Override public void unmount(Level level,BlockState state,BlockPos pos,BlockEntity be){
            if(be instanceof Store store){
                store.load.slots.deserializeNBT(level.registryAccess(),slots.serializeNBT(level.registryAccess()));
                store.load.touch();
            }
        }
        @Override public int getSlots(){return slots.getSlots();}
        @Override public int getSlotLimit(int slot){return slots.getSlotLimit(slot);}
        @Override public ItemStack getStackInSlot(int slot){return slots.getStackInSlot(slot);}
        @Override public boolean isItemValid(int slot,ItemStack in){return slots.isItemValid(slot,in);}
        @Override public void setStackInSlot(int slot,ItemStack value){slots.setStackInSlot(slot,value.copy());}
        @Override public ItemStack insertItem(int slot,ItemStack in,boolean simulate){return slots.insertItem(slot,in,simulate);}
        @Override public ItemStack extractItem(int slot,int amount,boolean simulate){return slots.extractItem(slot,amount,simulate);}
    }
}
