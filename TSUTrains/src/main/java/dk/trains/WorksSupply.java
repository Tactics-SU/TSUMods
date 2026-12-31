package dk.trains;

import appeng.api.networking.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import appeng.api.implementations.items.IAEItemPowerStorage;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.StorageHelper;
import de.mari_023.ae2wtlib.api.AE2wtlibComponents;
import de.mari_023.ae2wtlib.wct.CraftingTerminalHandler;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Only the centre uses power and a channel. The wings extend the same node network. No AE classes are needed in Works. */
final class WorksSupply {
    static void init(net.neoforged.bus.api.IEventBus bus){
        bus.addListener((RegisterCapabilitiesEvent event)->event.registerBlockEntity(
                appeng.api.AECapabilities.IN_WORLD_GRID_NODE_HOST,Works.DISPLAY.get(),
                (display,context)->display instanceof Wired wired?wired:null));
    }
    static Works.Display create(BlockPos pos,BlockState state){return new Wired(pos,state);}
    private static final class Wired extends Works.Display implements IInWorldGridNodeHost {
        private static final IGridNodeListener<Wired> LISTENER=new IGridNodeListener<>(){
            public void onSaveChanges(Wired be,IGridNode node){be.setChanged();}
            public void onInWorldConnectionChanged(Wired be,IGridNode node){be.updateSockets(node);}
        };
        private final IManagedGridNode link;
        private final java.util.Set<Direction> faces;
        Wired(BlockPos pos,BlockState state){
            super(pos,state);
            var front=state.getValue(Works.FRONT);
            faces=java.util.EnumSet.of(Direction.DOWN,front.getOpposite(),front.getClockWise(),front.getCounterClockWise());
            link=GridHelper.createManagedNode(this,LISTENER).setInWorldNode(true)
                    .setExposedOnSides(faces).setVisualRepresentation(Works.ITEM.get());
            if(state.getValue(Works.PART)==Works.CENTER)link.setFlags(GridFlags.REQUIRE_CHANNEL).setIdlePowerUsage(TrainConfig.idle());
            else link.setIdlePowerUsage(0);
        }
        @Override public IGridNode getGridNode(Direction side){return faces.contains(side)?link.getNode():null;}
        private void updateSockets(IGridNode node){
            if(level==null||level.isClientSide||isRemoved())return;
            int mask=0;
            var state=getBlockState();
            var front=state.getValue(Works.FRONT);
            int part=state.getValue(Works.PART);
            for(var side:node.getConnectedSides()){
                // Hide the internal joins between the three cabinets.
                if(side==front.getClockWise()&&part<2||side==front.getCounterClockWise()&&part>0)continue;
                mask|=1<<side.ordinal();
            }
            if(mask!=connections){
                connections=mask;
                level.sendBlockUpdated(worldPosition,state,state,net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
            }
        }
        @Override void owner(net.minecraft.world.entity.player.Player player){link.setOwningPlayer(player);}
        @Override public void onLoad(){
            super.onLoad();
            if(!level.isClientSide)GridHelper.onFirstTick(this,be->{
                if(!be.isRemoved()&&!be.link.isReady())be.link.create(be.level,be.worldPosition);
            });
        }
        @Override public void setRemoved(){link.destroy();super.setRemoved();}
        @Override public void onChunkUnloaded(){link.destroy();super.onChunkUnloaded();}
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider lookup){
            super.saveAdditional(tag,lookup);
            link.saveToNBT(tag);
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider lookup){
            super.loadAdditional(tag,lookup);
            if(!link.isReady())link.loadFromNBT(tag);
        }
    }

    static Works.Menu.Supply plan(ServerPlayer player,net.minecraft.world.level.block.entity.BlockEntity display,
            java.util.List<net.neoforged.neoforge.common.crafting.SizedIngredient> parts,int[] supplied){
        if(!(display instanceof Wired wired)||!wired.link.isActive())return null;
        var grid=wired.link.getGrid();
        if(grid==null)return null;
        var storage=grid.getStorageService().getInventory();
        var source=IActionSource.ofPlayer(player);
        var needed=new java.util.LinkedHashMap<AEItemKey,Integer>();
        for(int i=0;i<parts.size();i++){
            var part=parts.get(i);
            for(var stack:part.ingredient().getItems()){
                if(stack.isEmpty()||!part.ingredient().test(stack))continue;
                var key=AEItemKey.of(stack);
                int prior=needed.getOrDefault(key,0);
                long available=StorageHelper.poweredExtraction(grid.getEnergyService(),storage,key,
                        (long)prior+part.count()-supplied[i],source,appeng.api.config.Actionable.SIMULATE);
                if(available<=prior)continue;
                supplied[i]+=(int)available-prior;
                needed.put(key,(int)available);
                if(supplied[i]==part.count())break;
            }
        }
        return new Plan(player,grid,needed);
    }

    private record Plan(ServerPlayer player,IGrid grid,java.util.Map<AEItemKey,Integer> needed) implements Works.Menu.Supply {
        public Works.Menu.Status request(Assembly.Bill bill){return WorksSupply.request(player,bill,grid);}
        public boolean consume(){
            var storage=grid.getStorageService().getInventory();
            var source=IActionSource.ofPlayer(player);
            var taken=new java.util.LinkedHashMap<AEItemKey,Integer>();
            for(var entry:needed.entrySet()){
                var key=entry.getKey();
                int amount=(int)StorageHelper.poweredExtraction(grid.getEnergyService(),storage,key,entry.getValue(),source);
                if(amount>0)taken.put(key,amount);
                if(amount==entry.getValue())continue;
                // The network may lose power or stock between simulation and extraction.
                taken.forEach((item,count)->{
                    int left=count-(int)storage.insert(item,count,appeng.api.config.Actionable.MODULATE,source);
                    if(left>0)player.getInventory().placeItemBackInInventory(item.toStack(left));
                });
                return false;
            }
            return true;
        }
    }

    static Works.Menu.Status wireless(ServerPlayer player,Assembly.Bill bill){return request(player,bill,null);}
    private static Works.Menu.Status request(ServerPlayer player,Assembly.Bill bill,IGrid wired){
        return net.neoforged.fml.ModList.get().isLoaded("ae2wtlib")?
                Wireless.request(player,bill,wired):Works.Menu.Status.UNAVAILABLE;
    }

    private static final class Wireless {
        static Works.Menu.Status request(ServerPlayer player,Assembly.Bill bill,IGrid wired){
            var handler=CraftingTerminalHandler.getCraftingTerminalHandler(player);
            var terminal=handler.getCraftingTerminal();
            if(terminal.isEmpty()||!terminal.getOrDefault(AE2wtlibComponents.PICK_BLOCK,false))
                return Works.Menu.Status.TERMINAL;
            if(!player.isCreative()&&terminal.getItem() instanceof IAEItemPowerStorage power
                    &&power.getAECurrentPower(terminal)<=0)return Works.Menu.Status.POWER;
            if(!handler.inRange())return Works.Menu.Status.OFFLINE;
            var grid=handler.getTargetGrid();
            if(grid==null||!grid.getEnergyService().isNetworkPowered())return Works.Menu.Status.OFFLINE;
            // The station already counted everything usable on this grid.
            if(grid==wired)return bill.ready()?Works.Menu.Status.ENOUGH:Works.Menu.Status.SAME;
            return transfer(player,bill,grid);
        }
    }

    private static Works.Menu.Status transfer(ServerPlayer player,Assembly.Bill bill,IGrid grid){
        var storage=grid.getStorageService().getInventory();
        var source=IActionSource.ofPlayer(player);
        var inv=player.getInventory();
        boolean moved=false,missing=false,full=false;
        for(int i=0;i<bill.parts().size();i++){
            var part=bill.parts().get(i);
            int need=part.count()-bill.have()[i];
            if(need<=0)continue;
            // Try all accepted tag members, filling existing stacks before empty slots.
            for(int pass=0;pass<2&&need>0;pass++){
                for(var item:part.ingredient().getItems()){
                    if(need==0)break;
                    if(item.isEmpty()||!part.ingredient().test(item))continue;
                    var key=AEItemKey.of(item);
                    for(int slot=0;slot<inv.items.size()&&need>0;slot++){
                        var current=inv.getItem(slot);
                        if(current.isEmpty()!=(pass==1))continue;
                        if(!current.isEmpty()&&!ItemStack.isSameItemSameComponents(item,current))continue;
                        int room=Math.min(inv.getMaxStackSize(),item.getMaxStackSize())-current.getCount();
                        if(room<=0)continue;
                        int amount=(int)StorageHelper.poweredExtraction(grid.getEnergyService(),storage,key,
                                Math.min(need,room),source);
                        if(amount==0)break;
                        inv.setItem(slot,item.copyWithCount(current.getCount()+amount));
                        inv.setChanged();
                        moved=true;
                        need-=amount;
                    }
                }
            }
            if(need>0){
                missing=true;
                full|=inv.getFreeSlot()<0;
            }
        }
        if(!missing)return moved?Works.Menu.Status.DONE:Works.Menu.Status.ENOUGH;
        if(full)return Works.Menu.Status.FULL;
        return moved?Works.Menu.Status.PARTIAL:Works.Menu.Status.EMPTY;
    }
}
