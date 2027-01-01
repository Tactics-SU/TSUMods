package su.tactics.engineering;

import java.lang.ref.WeakReference;
import java.util.List;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import su.tactics.engineering.api.*;

final class Port extends BaseContainerBlockEntity implements WorldlyContainer,Portable {
    static final class Face extends Block implements EntityBlock {
        Face() { super(Properties.of().strength(3)); }
        public BlockEntity newBlockEntity(BlockPos pos,BlockState s) { return new Port(pos,s); }
        @Override protected InteractionResult useWithoutItem(BlockState s,Level level,BlockPos pos,Player player,BlockHitResult hit) {
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof Port port) player.openMenu(port);
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        @Override protected List<ItemStack> getDrops(BlockState state,LootParams.Builder ctx) {
            return Portable.drops(super.getDrops(state,ctx),ctx);
        }
        @Override public BlockState playerWillDestroy(Level level,BlockPos pos,BlockState s,Player p) {
            Portable.creative(level,pos,p);
            return super.playerWillDestroy(level,pos,s,p);
        }
        @Override public void setPlacedBy(Level level,BlockPos pos,BlockState s,LivingEntity placer,ItemStack stack) {
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof Port port)
                port.restoreLocal(Portable.local(stack),level.registryAccess());
        }
    }
    private WeakReference<BlockEntity> owner = new WeakReference<>(null);
    private NonNullList<ItemStack> items=NonNullList.withSize(9,ItemStack.EMPTY);
    private static final int[] SLOTS={0};
    Port(BlockPos p, BlockState s) { super(Parts.PORT_TYPE.get(),p,s); }

    boolean busyFor(BlockEntity be) {
        var old=owner.get();
        return old!=null && old!=be && Machines.inspect(old).ports().contains(this);
    }
    boolean bind(BlockEntity be) {
        if (owner.get()==be) return true;
        if (busyFor(be)) return false;
        owner=new WeakReference<>(be);
        level.invalidateCapabilities(worldPosition);
        return true;
    }
    public int getContainerSize(){return 1;}
    protected NonNullList<ItemStack> getItems(){return items;}
    protected void setItems(NonNullList<ItemStack> value){items=value;}
    protected Component getDefaultName(){return Component.translatable("block.tsuengineering.item_port");}
    protected AbstractContainerMenu createMenu(int id,Inventory inv){return new PanelMenu(id,inv,this,false);}
    public int[] getSlotsForFace(Direction side){return SLOTS;}
    public boolean canTakeItemThroughFace(int slot,ItemStack s,Direction face){return false;}
    public boolean canPlaceItemThroughFace(int slot,ItemStack s,Direction face){return accepts(slot,s);}
    public boolean canPlaceItem(int slot,ItemStack s){return slot==0 && !(s.getItem() instanceof Portable.Item);}
    private boolean accepts(int slot,ItemStack s) {
        var be=owner.get();
        return slot==0 && !isRemoved() && canPlaceItem(slot,s) && be!=null
            && Machines.inspect(be).ports().contains(this) && ((MachineController)be).accepts(this,slot,s);
    }
    private final InvWrapper writer=new InvWrapper(this);
    final IItemHandler automation=new IItemHandler() {
        public int getSlots(){return 1;}
        public ItemStack getStackInSlot(int i){return i!=0 || isRemoved()?ItemStack.EMPTY:getItem(i).copy();}
        public int getSlotLimit(int i){return getMaxStackSize();}
        public boolean isItemValid(int i,ItemStack s){return accepts(i,s);}
        public ItemStack insertItem(int i,ItemStack s,boolean simulate){return accepts(i,s)?writer.insertItem(i,s,simulate):s;}
        public ItemStack extractItem(int i,int amount,boolean simulate){return ItemStack.EMPTY;}
    };
    // Retain every old slot until the player takes it. Only slot zero is exposed.
    @Override public void setChanged() {
        if(items!=null && items.get(0).isEmpty()) {
            for(int i=1;i<items.size();i++) if(!items.get(i).isEmpty()){
                items.set(0,items.set(i,ItemStack.EMPTY));
                break;
            }
        }
        super.setChanged();
    }
    int reserve() {
        int n=0;
        for(int i=1;i<items.size();i++) if(!items.get(i).isEmpty())n++;
        return n;
    }
    public CompoundTag packLocal(HolderLookup.Provider access){return Portable.save(items,access);}
    public void restoreLocal(CompoundTag data,HolderLookup.Provider access){
        if(!data.isEmpty()) {ContainerHelper.loadAllItems(data,items,access); setChanged();}
    }
    protected void saveAdditional(CompoundTag tag,HolderLookup.Provider access){
        super.saveAdditional(tag,access);
        ContainerHelper.saveAllItems(tag,items,access);
    }
    protected void loadAdditional(CompoundTag tag,HolderLookup.Provider access){
        super.loadAdditional(tag,access);
        items.clear();
        ContainerHelper.loadAllItems(tag,items,access);
        if(items.get(0).isEmpty() && reserve()>0)setChanged();
    }
}
