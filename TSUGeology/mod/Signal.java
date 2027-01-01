package tsu.geology.mod;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

record Signal(int mode,int value,int sector,boolean complete,int method) implements CustomPacketPayload {
    static final int ANY=3;
    Signal(int mode,int value,int sector,boolean complete){this(mode,value,sector,complete,mode);}
    static int mode(net.minecraft.nbt.CompoundTag t){
        return t.getBoolean("gpDetect")?ANY:Math.floorMod(t.getInt("gpMethod"),4);
    }
    static void cycle(net.minecraft.nbt.CompoundTag t,int direction){
        t.putInt("gpMethod",Math.floorMod(mode(t)+direction,4));t.remove("gpDetect");
    }
    int soundDelay(int threshold){
        if(!complete)return 0;
        int power=Math.abs(value);
        if(mode==ANY)return power>=threshold?20:0;
        return power>=3?4+(100-power)*20/100:0;
    }
    static final Type<Signal> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsugeology","signal"));
    public Type<Signal> type(){return TYPE;}
    static final StreamCodec<ByteBuf,Signal> CODEC=StreamCodec.of(
        (b,s)->b.writeByte(s.mode).writeByte(s.value).writeByte(s.sector).writeBoolean(s.complete).writeByte(s.method),
        b->new Signal(b.readByte(),b.readByte(),b.readByte(),b.readBoolean(),b.readUnsignedByte()));
    String direction(float yaw){
        if(sector<0||value==0)return "";
        int turn=Math.floorMod(sector-Math.round(yaw/45),8);
        return turn==0?"^":turn==4?"v":turn<4?">":"<";
    }
    record Control(int action) implements CustomPacketPayload {
        static final Type<Control> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsugeology","control"));
        public Type<Control> type(){return TYPE;}
        static final StreamCodec<ByteBuf,Control> CODEC=StreamCodec.of((b,s)->b.writeByte(s.action),b->new Control(b.readUnsignedByte()));
    }
}
