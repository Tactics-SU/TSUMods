package tsu.geology.mod;

import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

final class RigMenu extends AbstractContainerMenu {
    private static final DeferredRegister<MenuType<?>> MENUS=DeferredRegister.create(Registries.MENU,"tsugeology");
    static final Supplier<MenuType<RigMenu>> TYPE=MENUS.register("rb_well",()->new MenuType<>((i,p)->new RigMenu(i,p,null),FeatureFlags.DEFAULT_FLAGS));
    static void register(IEventBus bus){MENUS.register(bus);}
    private final Rig rig;
    private int last=-1,notice;
    final SimpleContainerData data=new SimpleContainerData(12);
    RigMenu(int id,Inventory inv,Rig rig){
        super(TYPE.get(),id);this.rig=rig;addDataSlots(data);
        var c=rig==null?new SimpleContainer(4):rig.slots;
        addSlot(new Slot(c,0,18,112){public boolean mayPlace(ItemStack s){return s.is(Rig.rod.get());}});
        addSlot(new Slot(c,1,100,112){public boolean mayPlace(ItemStack s){return s.is(Rig.empty.get());}});
        addSlot(new Slot(c,2,248,112){public boolean mayPlace(ItemStack s){return false;}});
        addSlot(new Slot(c,3,174,112){public boolean mayPlace(ItemStack s){return s.is(Rig.bit.get());}});
        for(int i=0;i<36;i++)addSlot(new Slot(inv,(i+9)%36,61+i%9*18,i<27?140+i/9*18:198));
        update();
    }
    public boolean stillValid(Player p){
        return rig==null||p instanceof ServerPlayer sp&&p.isAlive()&&!p.isSpectator()&&p.level()==rig.getLevel()
            &&p.level().dimension()==Level.OVERWORLD&&!rig.isRemoved()&&rig.readable()
            &&rig.getBlockPos().closerToCenterThan(p.position(),7)&&p.level().hasChunkAt(rig.getBlockPos())&&p.level().getBlockEntity(rig.getBlockPos())==rig;
    }
    public ItemStack quickMoveStack(Player player,int index){
        if(index<0||index>=slots.size()||!stillValid(player))return ItemStack.EMPTY;
        var from=slots.get(index);var stack=from.getItem();if(stack.isEmpty())return ItemStack.EMPTY;
        var copy=stack.copy();int dest=stack.is(Rig.bit.get())?3:stack.is(Rig.rod.get())?0:stack.is(Rig.empty.get())?1:-1;
        if(index<4){if(!moveItemStackTo(stack,4,40,true))return ItemStack.EMPTY;}
        else if(dest>=0){if(!moveItemStackTo(stack,dest,dest+1,false))return ItemStack.EMPTY;}
        else if(!(index<31?moveItemStackTo(stack,31,40,false):moveItemStackTo(stack,4,31,false)))return ItemStack.EMPTY;
        if(stack.isEmpty())from.setByPlayer(ItemStack.EMPTY);else from.setChanged();from.onTake(player,stack);return copy;
    }
    private void update(){
        if(rig==null)return;var h=rig.hole;
        data.set(0,rig.status());data.set(1,h.size());data.set(2,rig.collar());data.set(3,rig.limit());
        data.set(4,h.energy%1000);data.set(5,h.energy/1000);data.set(6,h.run?1:0);data.set(7,h.run&&rig.fault==0&&!h.fast?h.rate:0);
        data.set(8,rig.rods());data.set(9,h.fast&&h.run?10:1);data.set(10,notice);data.set(11,rig.reserved.isEmpty()?0:1);
    }
    public void broadcastChanges(){update();super.broadcastChanges();}
    public boolean clickMenuButton(Player player,int button){
        if(!(player instanceof ServerPlayer p)||rig==null||p.containerMenu!=this||!stillValid(p)||last==p.tickCount)return false;
        last=p.tickCount;notice=0;var h=rig.hole;rig.fault=RigLayout.inspect(p.serverLevel(),rig.getBlockPos());
        if(button==1&&h.run)h.toggle(false);
        else if(rig.fault!=0||h.run)return false;
        else if(button==7){
            if(!h.canPack()){rig.returnCase(p.serverLevel());notice=2;}
            else notice=!rig.slots.getItem(2).isEmpty()?3:rig.pack()?5:4;
        }
        else if(button==1){
            if(!rig.slots.getItem(2).isEmpty())notice=3;
            else if(h.bottom||rig.limit()<h.size())notice=h.bottom?2:6;
            else if(!rig.hasBit())notice=7;
            else if(!rig.reserve())notice=4;
            else {h.target=rig.limit();h.toggle(p.isCreative());}
        }else return false;
        rig.setChanged();broadcastChanges();return true;
    }
}
