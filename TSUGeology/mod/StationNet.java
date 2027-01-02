package tsu.geology.mod;

import io.netty.buffer.ByteBuf;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadHandler;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

final class StationNet {
    record Action(int op,int param,UUID ref) implements CustomPacketPayload {
        Action(int op,int param){this(op,param,new UUID(0,0));}
        static final Type<Action> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsugeology","gs_action"));
        public Type<Action> type(){return TYPE;}
        static final StreamCodec<ByteBuf,Action> CODEC=StreamCodec.of((b,s)->b.writeByte(s.op).writeInt(s.param).writeLong(s.ref.getMostSignificantBits()).writeLong(s.ref.getLeastSignificantBits()),b->new Action(b.readUnsignedByte(),b.readInt(),new UUID(b.readLong(),b.readLong())));
    }
    record View(int menu,long pos,int method,int sector,int energy,int ticks,int fault,boolean run,int dock,boolean fast,byte[] sheet,int focus) implements CustomPacketPayload {
        View(int menu,long pos,int method,int sector,int energy,int ticks,int fault,boolean run,int dock,boolean fast,byte[] sheet){
            this(menu,pos,method,sector,energy,ticks,fault,run,dock,fast,sheet,-1);
        }
        static final Type<View> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsugeology","gs_view"));
        public Type<View> type(){return TYPE;}
        static final StreamCodec<ByteBuf,View> CODEC=StreamCodec.of((b,v)->b.writeInt(v.menu).writeLong(v.pos).writeByte(v.method).writeByte(v.sector).writeInt(v.energy).writeShort(v.ticks).writeByte(v.fault).writeBoolean(v.run).writeInt(v.dock).writeBoolean(v.fast).writeBytes(v.sheet).writeShort(v.focus),
            b->new View(b.readInt(),b.readLong(),b.readUnsignedByte(),b.readUnsignedByte(),b.readInt(),b.readUnsignedShort(),b.readUnsignedByte(),b.readBoolean(),b.readInt(),b.readBoolean(),read(b),b.readShort()));
        static byte[] read(ByteBuf b){byte[] s=new byte[1024];b.readBytes(s);return s;}
    }
    record Sheet(UUID ref,byte[] cells,byte[] fine) implements CustomPacketPayload {
        Sheet(UUID ref,byte[] cells){this(ref,cells,null);}
        static final Type<Sheet> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsugeology","field_page"));
        public Type<Sheet> type(){return TYPE;}
        static final StreamCodec<ByteBuf,Sheet> CODEC=StreamCodec.of((b,s)->{
            b.writeLong(s.ref.getMostSignificantBits()).writeLong(s.ref.getLeastSignificantBits()).writeBytes(s.cells);
            byte[] extra=s.fine==null?new byte[0]:Archive.pack(s.fine);b.writeShort(extra.length).writeBytes(extra);
        },b->{
            var id=new UUID(b.readLong(),b.readLong());byte[] cells=new byte[3072];b.readBytes(cells);
            int size=b.readUnsignedShort();if(size>Detail.AREA*3+128)throw new IllegalArgumentException("detail size");
            byte[] extra=new byte[size];b.readBytes(extra);return new Sheet(id,cells,size==0?null:Archive.unpack(extra,true));
        });
    }
    record Core(CompoundTag sample) implements CustomPacketPayload {
        static final Type<Core> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsugeology","field_core"));
        public Type<Core> type(){return TYPE;}
        static final StreamCodec<ByteBuf,Core> CODEC=net.minecraft.network.codec.ByteBufCodecs.COMPOUND_TAG.map(Core::new,Core::sample);
    }
    record Grid(CompoundTag data) implements CustomPacketPayload {
        static final Type<Grid> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsugeology","survey_grid"));
        public Type<Grid> type(){return TYPE;}
        static final StreamCodec<ByteBuf,Grid> CODEC=net.minecraft.network.codec.ByteBufCodecs.COMPOUND_TAG.map(Grid::new,Grid::data);
    }
    static volatile IPayloadHandler<Grid> gridReceiver=(s,c)->{};
    static volatile IPayloadHandler<Core> coreReceiver=(s,c)->{};
    static volatile IPayloadHandler<Sheet> pageReceiver=(s,c)->{};
    static volatile IPayloadHandler<View> receiver=(v,c)->{};
    static final Map<ServerPlayer,Integer> last=new WeakHashMap<>(),polls=new WeakHashMap<>(),corePolls=new WeakHashMap<>();
    static void network(PayloadRegistrar r){
        r.playToClient(Grid.TYPE,Grid.CODEC,(s,c)->gridReceiver.handle(s,c));
        r.playToClient(Core.TYPE,Core.CODEC,(s,c)->coreReceiver.handle(s,c));
        r.playToClient(Sheet.TYPE,Sheet.CODEC,(s,c)->pageReceiver.handle(s,c));
        r.playToClient(View.TYPE,View.CODEC,(v,c)->receiver.handle(v,c));
        r.playToServer(Action.TYPE,Action.CODEC,(a,c)->{
            if(!(c.player() instanceof ServerPlayer p)||p.isSpectator()||!p.isAlive()||p.level().dimension()!=Level.OVERWORLD)return;
            boolean poll=a.op==8||a.op==11||a.op==12;
            var rate=a.op==11?corePolls:poll?polls:last;
            if(p.tickCount-rate.getOrDefault(p,-20)<(poll?2:1))return;
            rate.put(p,p.tickCount);
            if(a.op==9){
                if(p.containerMenu instanceof StationMenu m&&m.containerId==(a.param>>>10))m.clickMenuButton(p,100+(a.param&1023));
                return;
            }
            var stack=FieldSearch.held(p);if(stack.isEmpty())return;
            var t=tag(stack);var store=FieldStore.get(p.serverLevel());
            if(a.op==14&&a.param>=0&&a.param<4){
                DisplayScale.read(t).next(a.param>=2,a.param%2==0?-1:1).save(t);
                stack.set(DataComponents.CUSTOM_DATA,CustomData.of(t));
            }else if(a.op==15&&a.param>=0&&a.param<=4){
                t.putInt("gpGridLayer",a.param);t.putInt("gpLayer",a.param<3?a.param:3);
                stack.set(DataComponents.CUSTOM_DATA,CustomData.of(t));
            }else if(a.op==13&&a.param>=0&&GpItem.charge(stack)>0){
                var saved=store.survey(t,a.param>>>13,a.ref);if(saved==null)return;
                var sheet=RunSheet.load(saved);int i=a.param&8191;
                if(sheet==null||i>=sheet.values.length||sheet.values[i]<-100)return;
                var point=BlockPos.of(saved.getLong("base")).offset(sheet.dx(i),0,sheet.dz(i));
                t.putLong("gpWaypoint2",point.asLong());t.putInt("gpTarget",-1);
                stack.set(DataComponents.CUSTOM_DATA,CustomData.of(t));
            }else if(a.op==12&&GpItem.charge(stack)>0){
                var grid=store.survey(t,a.param,a.ref);
                if(grid!=null){grid.putUUID("ref",a.ref);c.reply(new Grid(grid));}
            }else if(a.op==10&&GpItem.charge(stack)>0){
                int added=0,duplicate=0,bad=0;var inv=p.getInventory();
                for(int i=0;i<inv.getContainerSize();i++){
                    var box=inv.getItem(i);if(!(box.getItem() instanceof CoreBox))continue;
                    switch(store.recordCore(t,tag(box))){case 1->added++;case 0->duplicate++;default->bad++;}
                }
                if(added>0)stack.set(DataComponents.CUSTOM_DATA,CustomData.of(t));
                p.displayClientMessage(Component.literal("ГП-1: записано "+added+", уже есть "+duplicate+", отказ "+bad),false);
                if(FieldTrace.enabled)FieldTrace.log("server cores added={} duplicate={} refused={}",added,duplicate,bad);
            }else if(a.op==11&&GpItem.charge(stack)>0){
                var saved=store.core(t,a.param,a.ref);if(saved!=null)c.reply(new Core(saved));
            }else if(a.op==8){
                var pages=t.getList("gpArchive",10);var ref=pages.getCompound(a.param);
                if(!ref.hasUUID("ref")||!a.ref.equals(ref.getUUID("ref"))||GpItem.charge(stack)==0)return;
                var cells=store.at(t,a.param);
                if(FieldTrace.enabled)FieldTrace.log("server send index={} ref={} {}",a.param,a.ref,FieldTrace.stats(cells));
                if(cells!=null)c.reply(new Sheet(a.ref,cells,store.detail(ref)));
            }else if(a.op==7&&a.param>=0&&a.param<=3){
                CustomData.update(DataComponents.CUSTOM_DATA,stack,n->n.putInt("gpLayer",a.param));
            }else if(a.op==5&&(a.param==-1||GpItem.charge(stack)>0&&store.navigate(t,a.param,a.ref))){
                t.remove("gpWaypoint2");if(a.param==-1)t.putInt("gpTarget",-1);
                if(FieldTrace.enabled)FieldTrace.log("server course target={} {}",t.getInt("gpTarget"),FieldTrace.meta(t));
                stack.set(DataComponents.CUSTOM_DATA,CustomData.of(t));
            }
        });
    }
    static GS find(ServerPlayer p,BlockPos pos){
        var c=p.serverLevel().getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return c!=null&&c.getBlockEntity(pos) instanceof GS gs?gs:null;
    }
    static CompoundTag tag(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();}
    static void open(ServerPlayer p,GS gs){
        if(p.isSpectator()||!gs.readable())return;
        gs.fault=gs.inspect();
        if(FieldTrace.enabled)FieldTrace.log("server open source={} pos={} fault={} charge={}",gs.id,gs.getBlockPos(),gs.fault,gs.dockCharge());
        if(p.openMenu(new SimpleMenuProvider((id,inv,user)->new StationMenu(id,inv,gs),Component.literal("ГС-1"))).isPresent())send(p,gs);
    }
    static void send(ServerPlayer p,GS gs){
        var a=gs.scan;
        if(gs.survey!=null){
            var t=gs.survey.save();t.putInt("menu",p.containerMenu.containerId);t.putLong("base",gs.getBlockPos().asLong());
            t.putInt("energy",a.energy);t.putInt("fault",gs.fault);t.putInt("rate",GS.tuning.methods().get(gs.survey.method).fePerTick());
            PacketDistributor.sendToPlayer(p,new Grid(t));return;
        }
        PacketDistributor.sendToPlayer(p,new View(p.containerMenu.containerId,gs.getBlockPos().asLong(),a.method,a.sector,a.energy,a.ticks(),gs.fault,a.run,gs.dockCharge(),a.fast,a.view(),a.focus));
    }
}
