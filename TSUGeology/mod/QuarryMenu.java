package tsu.geology.mod;

import java.util.function.Supplier;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

final class QuarryMenu extends AbstractContainerMenu {
    private static final DeferredRegister<MenuType<?>> MENUS=DeferredRegister.create(Registries.MENU,"tsugeology");
    static final Supplier<MenuType<QuarryMenu>> TYPE=MENUS.register("rkk",()->new MenuType<>((i,p)->new QuarryMenu(i,p,null),FeatureFlags.DEFAULT_FLAGS));
    static void register(IEventBus bus){MENUS.register(bus);}
    record Order(int menu,int op,int upper,int lower,int floor) implements CustomPacketPayload {
        static final Type<Order> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsugeology","rkk_order"));
        public Type<Order> type(){return TYPE;}
        static final StreamCodec<ByteBuf,Order> CODEC=StreamCodec.of((b,o)->b.writeInt(o.menu).writeByte(o.op).writeByte(o.upper).writeByte(o.lower).writeShort(o.floor),
            b->new Order(b.readInt(),b.readUnsignedByte(),b.readUnsignedByte(),b.readUnsignedByte(),b.readShort()));
    }
    static void network(PayloadRegistrar r){
        r.playToServer(Order.TYPE,Order.CODEC,(o,c)->{
            if(c.player() instanceof ServerPlayer p&&p.containerMenu instanceof QuarryMenu m&&m.containerId==o.menu)m.apply(p,o);
        });
    }
    final SimpleContainerData data=new SimpleContainerData(27);
    private final Quarry q;
    private int last=-1;
    QuarryMenu(int id,Inventory inv,Quarry quarry){
        super(TYPE.get(),id);q=quarry;addDataSlots(data);
        var c=q==null?new SimpleContainer(18):q.drive.buffer;
        for(int i=0;i<18;i++)addSlot(new Slot(c,i,78+i%9*18,106+i/9*18){public boolean mayPlace(ItemStack s){return false;}});
        addSlot(new Slot(q==null?new SimpleContainer(1):q.drive.mount,0,29,116){
            boolean idle(){return q==null?data.get(8)==0:!q.drive.running;}
            public boolean mayPlace(ItemStack s){var h=WorkHead.of(s);return idle()&&h!=null&&(q==null?data.get(23)==0||h==(data.get(23)==2?WorkHead.ROTOR:WorkHead.BUCKET):q.accepts(h));}
            public boolean mayPickup(Player p){return idle();}
            public int getMaxStackSize(){return 1;}
        });
        for(int i=0;i<36;i++)addSlot(new Slot(inv,(i+9)%36,78+i%9*18,i<27?149+i/9*18:207));
        update();
    }
    public boolean stillValid(Player p){return q==null||p instanceof ServerPlayer&&p.isAlive()&&!p.isSpectator()&&p.level()==q.getLevel()&&!q.isRemoved()
        &&p.getUUID().equals(q.drive.owner)&&q.getBlockPos().closerToCenterThan(p.position(),7)&&p.level().hasChunkAt(q.getBlockPos())&&p.level().getBlockEntity(q.getBlockPos())==q;}
    public ItemStack quickMoveStack(Player player,int index){
        if(index<0||index>=slots.size()||!stillValid(player)||!slots.get(index).mayPickup(player))return ItemStack.EMPTY;
        var from=slots.get(index);var stack=from.getItem();var copy=stack.copy();
        if(stack.isEmpty()||!(index<19?moveItemStackTo(stack,19,55,true):slots.get(18).mayPlace(stack)&&moveItemStackTo(stack,18,19,false)))return ItemStack.EMPTY;
        if(stack.isEmpty())from.setByPlayer(ItemStack.EMPTY);else from.setChanged();from.onTake(player,stack);return copy;
    }
    private void update(){
        if(q==null)return;var d=q.drive;
        var pass=d.settling;int depth=pass.active()?pass.depth:d.layer;
        var at=q.target(pass.active()?pass.cell(d.profile()):d.nextCell(),depth);
        int[] values={d.status,d.radius,d.floor,d.y(),d.mined%1000,d.mined/1000,d.energy%1000,d.energy/1000,d.running?1:0,d.preview?1:0,d.started()?1:0,
            d.lower,d.y()+d.layer,d.height,d.index,at.getX()&65535,at.getX()>>16,at.getZ()&65535,at.getZ()>>16,d.obstacle&65535,d.obstacle>>16,d.skipped%1000,d.skipped/1000,q.rk()?2:q.ek()?1:0,d.deployed?1:0,pass.active()?1:0,at.getY()};
        for(int i=0;i<values.length;i++)data.set(i,values[i]);
    }
    public void broadcastChanges(){update();super.broadcastChanges();}
    private void apply(ServerPlayer p,Order o){
        if(q==null||!stillValid(p)||o.op>3||last==p.tickCount)return;
        last=p.tickCount;var d=q.drive;
        if(!d.sweep.valid())return;
        if(o.op==3){
            if(!q.large()||d.running)return;
            if(d.deployed){Outriggers.fold(q);d.status=16;}
            else if(!Outriggers.deploy(q,p))d.status=17;
            else d.status=Outriggers.stable(q)?0:18;
            d.event("supports");q.sync();broadcastChanges();return;
        }
        boolean changed=o.upper!=d.radius||o.lower!=d.lower||o.floor!=d.floor;
        if(changed){
            if(d.running||d.started()&&(o.upper!=d.radius||o.lower!=d.lower))return;
            if(!Pit.valid(o.upper,o.lower,o.floor,d.y()+d.layer,Math.min(d.y(),d.y()+d.layer)))return;
            d.radius=o.upper;d.lower=o.lower;d.floor=o.floor;
            if(!d.started()){d.height=d.y()-o.floor+1;d.sweep.clear();}
            d.status=0;d.resetMotion();
        }
        if(o.op==1){
            if(!d.running&&d.y()<d.floor&&!d.unloading()&&!d.settling.active()){
                if(d.residual==0)return;
                d.settling.begin(d.layer,true);d.settling.fan=d.head()==WorkHead.BUCKET;d.residual=0;
            }
            if(!d.running&&q.large()&&(!d.deployed||!Outriggers.stable(q))){d.status=d.deployed?18:16;q.sync();broadcastChanges();return;}
            if(!d.running&&!q.accepts(d.head())){d.status=13;q.sync();broadcastChanges();return;}
            if(!d.running)d.startClearance();
            d.running=!d.running;d.creative=p.isCreative();d.status=0;d.preview=false;d.event(d.running?"start":"pause");
        }else if(o.op==2)d.preview=changed||!d.preview;
        q.sync();broadcastChanges();
    }
}
