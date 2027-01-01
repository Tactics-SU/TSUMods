package su.tactics.tsupollution.observe;

import io.netty.buffer.ByteBuf;
import java.util.*;
import net.minecraft.network.Utf8String;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadHandler;
import su.tactics.tsupollution.Pollution;

/** Optional, one response per poll. The player supplies no coordinates. Row-major, X first. */
public record LandFrame(String dimension,long step,int x,int z,List<Tile> cells) implements CustomPacketPayload {
    public static final int SIDE=2*Cloud.RADIUS+1;
    public record Tile(float healthy,float damage,boolean estimated) {
        public Tile {
            if(!Float.isFinite(healthy)||healthy<0||!(damage>=0&&damage<=1))throw new IllegalArgumentException("land");
        }
        public double current(){return healthy*(1-.75*damage);}
    }
    public LandFrame {
        if(step<0||dimension.isEmpty()||dimension.length()>256||cells.size()!=SIDE*SIDE)throw new IllegalArgumentException("area");
        cells=List.copyOf(cells);
    }
    public Tile get(int cx,int cz){
        int dx=cx-x,dz=cz-z;
        return dx<0||dz<0||dx>=SIDE||dz>=SIDE?null:cells.get(dz*SIDE+dx);
    }
    public static final Type<LandFrame> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsupollution","land"));
    public Type<LandFrame> type(){return TYPE;}
    public enum Poll implements CustomPacketPayload {
        INSTANCE;
        public static final Type<Poll> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsupollution","poll_land"));
        public Type<Poll> type(){return TYPE;}
    }
    public static final StreamCodec<ByteBuf,LandFrame> CODEC=StreamCodec.ofMember(LandFrame::write,LandFrame::read);
    private void write(ByteBuf out){
        Utf8String.write(out,dimension,256);out.writeLong(step).writeInt(x).writeInt(z);
        for(var c:cells)out.writeShort(c.estimated?65535:Math.min(65534,Math.round(c.healthy*10000))).writeShort(Math.round(c.damage*65535));
    }
    private static LandFrame read(ByteBuf in){
        String dim=Utf8String.read(in,256);long t=in.readLong();int x=in.readInt(),z=in.readInt();
        var data=new ArrayList<Tile>(SIDE*SIDE);
        for(int i=0;i<SIDE*SIDE;i++){
            int rate=in.readUnsignedShort();float damage=in.readUnsignedShort()/65535f;
            data.add(new Tile(rate==65535?0:rate/10000f,damage,rate==65535));
        }
        return new LandFrame(dim,t,x,z,data);
    }
    static LandFrame around(Pollution field,int cx,int cz){
        int x=cx-Cloud.RADIUS,z=cz-Cloud.RADIUS;
        var cells=new ArrayList<Tile>(SIDE*SIDE);
        for(int j=0;j<SIDE;j++)for(int i=0;i<SIDE;i++){
            var p=field.profile(x+i,z+j);
            cells.add(new Tile((float)p.absorptionPerMinute(),(float)((1-field.efficiency(x+i,z+j))/.75),p.estimated()));
        }
        return new LandFrame(field.dimension(),field.publishedAt(),x,z,cells);
    }
    private static final Map<ServerPlayer,Integer> last=new WeakHashMap<>();
    private static volatile IPayloadHandler<LandFrame> receiver=(frame,ctx)->{};
    public static void receiveWith(IPayloadHandler<LandFrame> handler){receiver=Objects.requireNonNull(handler);}
    static void register(RegisterPayloadHandlersEvent e){
        var r=e.registrar("1").optional();
        r.playToClient(TYPE,CODEC,(data,ctx)->receiver.handle(data,ctx));
        r.playToServer(Poll.TYPE,StreamCodec.unit(Poll.INSTANCE),(msg,ctx)->{
            if(!(ctx.player() instanceof ServerPlayer player)||!player.connection.hasChannel(TYPE))return;
            Integer then=last.get(player);
            if(then!=null&&player.tickCount-then<20)return;
            last.put(player,player.tickCount);
            ctx.reply(around(Observe.state(player.serverLevel()).field(),player.chunkPosition().x,player.chunkPosition().z));
        });
    }
}
