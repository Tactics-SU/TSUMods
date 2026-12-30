package dk.trains;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.items.SlotItemHandler;
import java.util.*;
import java.util.function.Predicate;

final class GoodsMenu extends AbstractContainerMenu {
    static final int SORT=32;
    static final java.util.function.Supplier<MenuType<GoodsMenu>> TYPE=BinMenu.MENUS.register("goods",
        ()->IMenuTypeExtension.create((id,inv,buf)->new GoodsMenu(id,inv,new Goods.Load[buf.readVarInt()],buf.readVarInt(),p->true)));
    static void init(){}
    static boolean open(Player player,BlockState body,BlockPos pos,AbstractContraptionEntity entity,Stock stock){
        if(player.level().isClientSide)return true;
        if(!(player instanceof ServerPlayer server)||player.isSpectator())return false;
        int n=stock.bins(),focus=(Engine.cell(body)%Layout.AREA/Layout.WIDTH)/(Layout.LENGTH/n);
        var loads=new Goods.Load[n];
        var level=player.level();
        for(int i=0;i<n;i++){
            var p=Bin.position(body,pos,stock,i);
            if(entity==null){
                if(!(level.getBlockEntity(p) instanceof Goods.Store store))return false;
                loads[i]=store.load;
            }else{
                var manager=entity.getContraption().getStorage();
                if(!(manager.getAllItemStorages().get(p) instanceof Goods.Load hold))return false;
                loads[i]=hold.onTrain(manager);
            }
        }
        Predicate<Player> valid=p->{
            if(p.level()!=level||p.isSpectator())return false;
            if(entity!=null){
                if(!entity.isAlive()||entity.level()!=level||p.distanceToSqr(entity.toGlobalVector(Vec3.atCenterOf(pos),1))>=64)return false;
                var all=entity.getContraption().getStorage().getAllItemStorages();
                for(int i=0;i<n;i++)if(all.get(Bin.position(body,pos,stock,i))!=loads[i])return false;
            }else{
                if(p.distanceToSqr(Vec3.atCenterOf(pos))>=64)return false;
                for(int i=0;i<n;i++)if(!(level.getBlockEntity(Bin.position(body,pos,stock,i)) instanceof Goods.Store store)
                        || store.load!=loads[i])return false;
            }
            return true;
        };
        server.openMenu(new SimpleMenuProvider((id,inv,p)->new GoodsMenu(id,inv,loads,focus,valid),
            Component.translatable("block.tsutrains.goods")),buf->{buf.writeVarInt(n);buf.writeVarInt(focus);});
        return true;
    }

    final Goods.Load[] loads;
    final Predicate<Player> valid;
    final int sectionSize;
    private final DataSlot selected=DataSlot.standalone();
    int revision;
    GoodsMenu(int id,Inventory inv,Goods.Load[] loads,int focus,Predicate<Player> valid){
        super(TYPE.get(),id);
        this.valid=valid;this.loads=loads;sectionSize=Goods.TOTAL/loads.length;
        selected.set(focus);addDataSlot(selected);
        for(int i=0;i<loads.length;i++){
            if(loads[i]==null)loads[i]=new Goods.Load(sectionSize,List.of());
            for(int j=0;j<sectionSize;j++)addSlot(new CargoSlot(i*sectionSize+j,0,0));
        }
        for(int i=0;i<36;i++)addSlot(new Slot(inv,(9+i)%36,0,0));
    }
    int section(){return selected.get();}

    // Network indices always address the original storage, regardless of filter and scroll.
    final class CargoSlot extends SlotItemHandler {
        final int compartment;
        boolean visible=true;
        CargoSlot(int id,int x,int y){
            super(loads[id/sectionSize],id%sectionSize,x,y);
            compartment=id/sectionSize;
        }
        @Override public boolean isActive(){return visible&&compartment==section();}
        @Override public void setChanged(){revision++;loads[compartment].touch();}
        @Override public int getMaxStackSize(ItemStack stack){return Math.min(64,stack.getMaxStackSize());}
    }
    // Vanilla slot coordinates are final. Only the client replaces the view at an existing index.
    void position(int id,int x,int y){
        Slot old=getSlot(id);
        if(old.x!=x||old.y!=y){
            Slot view=id<Goods.TOTAL?new CargoSlot(id,x,y):new Slot(old.container,old.getContainerSlot(),x,y);
            view.index=id;
            slots.set(id,view);
        }
        if(getSlot(id) instanceof CargoSlot cargo)cargo.visible=true;
    }
    @Override public boolean stillValid(Player p){return valid.test(p);}
    @Override public boolean clickMenuButton(Player p,int id){
        if(!stillValid(p)||!getCarried().isEmpty())return false;
        if(id>=0&&id<loads.length){selected.set(id);return true;}
        if(id!=SORT)return false;
        if(!p.level().isClientSide){
            var hold=loads[section()];
            var entries=hold.contents();
            entries.sort(Comparator.comparing(e->net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(e.stack().getItem())));
            int i=0;
            for(var e:entries)hold.setStackInSlot(i++,e.stack());
            while(i<hold.getSlots())hold.setStackInSlot(i++,ItemStack.EMPTY);
        }
        return true;
    }
    @Override public boolean canTakeItemForPickAll(ItemStack item,Slot slot){return (slot.index>=Goods.TOTAL||slot.index/sectionSize==section())&&super.canTakeItemForPickAll(item,slot);}
    @Override public void clicked(int id,int button,ClickType type,Player player){
        if(!stillValid(player)||id>=slots.size()||id>=0&&!getSlot(id).isActive())return;
        super.clicked(id,button,type,player);
    }
    @Override public ItemStack quickMoveStack(Player player,int id){
        if(!stillValid(player)||id<0||id>=slots.size())return ItemStack.EMPTY;
        var slot=getSlot(id);
        if(!slot.isActive()||!slot.hasItem()||!slot.mayPickup(player))return ItemStack.EMPTY;
        var stack=slot.getItem();var before=stack.copy();
        int start=section()*sectionSize;
        boolean moved=id<Goods.TOTAL?moveItemStackTo(stack,Goods.TOTAL,slots.size(),true)
                :moveItemStackTo(stack,start,start+sectionSize,false);
        if(!moved)return ItemStack.EMPTY;
        if(stack.isEmpty())slot.setByPlayer(ItemStack.EMPTY);else slot.setChanged();
        slot.onTake(player,stack);
        return before;
    }
}
