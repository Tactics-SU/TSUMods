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

/** Slot zero belongs to the controller, not to the viewer. Closing never drains it. */
final class StationMenu extends AbstractContainerMenu {
    private static final DeferredRegister<MenuType<?>> MENUS=DeferredRegister.create(Registries.MENU,"tsugeology");
    static final Supplier<MenuType<StationMenu>> TYPE=MENUS.register("gs_console",()->new MenuType<>((i,p)->new StationMenu(i,p,null),FeatureFlags.DEFAULT_FLAGS));
    static void register(IEventBus bus){MENUS.register(bus);}
    private final GS station;
    private final Player viewer;
    private int refresh,lastAction=-1;
    final SimpleContainerData report=new SimpleContainerData(4);
    private ItemStack reported=ItemStack.EMPTY;
    StationMenu(int id,Inventory inv,GS station){
        super(TYPE.get(),id);this.station=station;viewer=inv.player;addDataSlots(report);
        addSlot(new Slot(station==null?new SimpleContainer(1):station.dock,0,151,95){
            public boolean mayPlace(ItemStack stack){return stack.getItem() instanceof GpItem&&stack.getCount()==1;}
            public int getMaxStackSize(){return 1;}
        });
        for(int i=0;i<36;i++)addSlot(new Slot(inv,(i+9)%36,69+i%9*18,i<27?146+i/9*18:204));
    }
    public boolean stillValid(Player p){
        return station==null||p instanceof ServerPlayer sp&&p.isAlive()&&!p.isSpectator()&&p.level()==station.getLevel()
            &&p.level().dimension()==Level.OVERWORLD&&!station.isRemoved()&&station.readable()
            &&station.getBlockPos().closerToCenterThan(p.position(),7)&&StationNet.find(sp,station.getBlockPos())==station;
    }
    public ItemStack quickMoveStack(Player player,int index){
        if(index<0||index>=slots.size()||!stillValid(player))return ItemStack.EMPTY;
        Slot from=slots.get(index);var stack=from.getItem();if(stack.isEmpty())return ItemStack.EMPTY;
        var copy=stack.copy();
        if(index==0){if(!moveItemStackTo(stack,1,37,true))return ItemStack.EMPTY;}
        else if(slots.getFirst().mayPlace(stack)&&!slots.getFirst().hasItem()){
            if(!moveItemStackTo(stack,0,1,false))return ItemStack.EMPTY;
        }else if(stack.getItem() instanceof GpItem||!(index<28?moveItemStackTo(stack,28,37,false):moveItemStackTo(stack,1,28,false)))return ItemStack.EMPTY;
        if(stack.isEmpty())from.setByPlayer(ItemStack.EMPTY);else from.setChanged();
        from.onTake(player,stack);return copy;
    }
    public void broadcastChanges(){
        if(station!=null&&reported!=station.dock.getItem(0))report.set(0,0);
        super.broadcastChanges();
        if(station!=null&&viewer instanceof ServerPlayer p&&p.containerMenu==this&&++refresh%10==0&&stillValid(p))StationNet.send(p,station);
    }
    public boolean clickMenuButton(Player player,int button){
        if(!(player instanceof ServerPlayer p)||station==null||p.containerMenu!=this||!stillValid(p)||lastAction==p.tickCount)return false;
        lastAction=p.tickCount;var scan=station.scan;station.fault=station.inspect();
        if(station.survey!=null&&button!=3){
            var a=station.survey;if(station.fault!=0)return false;
            switch(button){
                case 1 -> {if(a.run)return false;a.select((a.sector+1)%4,a.azimuth);}
                case 2 -> {if(a.run){a.cancel();a.run=false;}else if(a.cursor<a.order.length){a.fast=p.isCreative();a.run=true;}}
                case 4 -> {if(a.run)return false;a.select(a.sector,(a.azimuth+1)%8);}
                case 5 -> {if(a.run)return false;station.toggleGrid();report.set(0,0);}
                case 6 -> {if(a.run)return false;a.radiusNext();}
                default -> {return false;}
            }
            station.setChanged();StationNet.send(p,station);return true;
        }
        switch(button){
            case 1 -> {if(!scan.run)scan.select(scan.method,scan.detailed()?scan.sector:(scan.sector+1)%9);}
            case 2 -> {if(scan.run)scan.run=false;else if(station.fault==0&&scan.remaining>0)scan.start(p.isCreative());}
            case 3 -> {
                reported=station.dock.getItem(0);
                var delta=station.copyToDock();
                report.set(0,delta!=null?1:reported.isEmpty()?2:3);
                report.set(1,delta==null?0:delta.added());report.set(2,delta==null?0:delta.changed());
                report.set(3,(report.get(3)+1)&32767);
            }
            default -> {if(button<100||button>=1124||station.fault!=0||scan.detailed()||!scan.focus(button-100))return false;}
        }
        if(FieldTrace.enabled)FieldTrace.log("server menu={} action={} pos={} run={} fast={} remaining={} fault={} dock={} report={}",containerId,button,station.getBlockPos(),scan.run,scan.fast,scan.remaining,station.fault,station.dockCharge(),report.get(0));
        station.setChanged();broadcastChanges();StationNet.send(p,station);return true;
    }
}
