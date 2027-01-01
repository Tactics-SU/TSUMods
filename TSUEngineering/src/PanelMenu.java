package su.tactics.engineering;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.function.Supplier;

final class PanelMenu extends AbstractContainerMenu {
    private static final DeferredRegister<MenuType<?>> MENUS=DeferredRegister.create(Registries.MENU,"tsuengineering");
    static final Supplier<MenuType<PanelMenu>> PORT=type("inlet",false), DRIVE=type("drive",true);
    static Supplier<MenuType<PanelMenu>> type(String name,boolean drive) {
        return MENUS.register(name,()->new MenuType<>((id,inv)->new PanelMenu(id,inv,null,drive),FeatureFlags.DEFAULT_FLAGS));
    }
    static void register(IEventBus bus){MENUS.register(bus);}
    final boolean drive;
    private final BlockEntity be;
    private final SimpleContainerData data=new SimpleContainerData(8);
    PanelMenu(int id,Inventory inv,BlockEntity be,boolean drive) {
        super((drive?DRIVE:PORT).get(),id);
        this.be=be;
        this.drive=drive;
        if(!drive)addSlot(new Slot(be instanceof Port p?p:new SimpleContainer(1),0,80,31));
        for(int i=0;i<27;i++)addSlot(new Slot(inv,9+i,8+i%9*18,78+i/9*18));
        for(int i=0;i<9;i++)addSlot(new Slot(inv,i,8+i*18,136));
        addDataSlots(data);
        refresh();
    }
    private void refresh(){
        if(be==null)return;
        for(int i=0;i<4;i++){
            int v=drive?((Drive)be).reading(i):((Port)be).reserve();
            data.set(i*2,v&65535);
            data.set(i*2+1,v>>>16);
        }
    }
    int value(int i){return (data.get(i*2)&65535)|(data.get(i*2+1)<<16);}
    public void broadcastChanges(){refresh();super.broadcastChanges();}
    public boolean stillValid(Player p){return be==null || Container.stillValidBlockEntity(be,p);}
    public ItemStack quickMoveStack(Player player,int index){
        if(drive)return ItemStack.EMPTY;
        var source=slots.get(index);
        var stack=source.getItem();
        var copy=stack.copy();
        if(stack.isEmpty() || !(index==0?moveItemStackTo(stack,1,37,true):moveItemStackTo(stack,0,1,false)))
            return ItemStack.EMPTY;
        if(stack.isEmpty())source.setByPlayer(ItemStack.EMPTY); else source.setChanged();
        source.onTake(player,stack);
        return copy;
    }
}
