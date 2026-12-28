package su.tactics.tsupollution.observe;

import io.netty.buffer.ByteBuf;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.network.Utf8String;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadHandler;
import net.neoforged.neoforge.network.registration.HandlerThread;
import su.tactics.tsupollution.Pollution;

/** Full replacement of a local area. Only atmospheric XZ cells cross the wire. */
public record Cloud(String dimension,long step,List<Cell> tiles) implements CustomPacketPayload {
    public record Cell(int x,int z,float value) {
        public Cell { if(!(value>0 && Float.isFinite(value)))throw new IllegalArgumentException("concentration"); }
    }
    public static final int RADIUS=12;
    private static final int MAX=(2*RADIUS+1)*(2*RADIUS+1);
    public static final Type<Cloud> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsupollution","cloud"));
    public static final StreamCodec<ByteBuf,Cloud> CODEC=StreamCodec.ofMember(Cloud::write,Cloud::read);
    private static volatile IPayloadHandler<Cloud> receiver=(frame,ctx)->{};
    public Cloud {
        if(step<0 || dimension.isEmpty() || dimension.length()>256 || tiles.size()>MAX) throw new IllegalArgumentException("cloud header");
        tiles=List.copyOf(tiles);
    }
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").executesOn(HandlerThread.MAIN).playToClient(TYPE,CODEC,(frame,ctx)->receiver.handle(frame,ctx));
    }
    public static void receiveWith(IPayloadHandler<Cloud> handler) { receiver=Objects.requireNonNull(handler); }
    public static Cloud around(Pollution field,int cx,int cz) {
        var cells=new ArrayList<Cell>();
        if(field.total()>0) for(int dx=-RADIUS;dx<=RADIUS;dx++)for(int dz=-RADIUS;dz<=RADIUS;dz++) {
            double c=field.concentration(cx+dx,cz+dz);
            if(c>0) cells.add(new Cell(cx+dx,cz+dz,(float)Math.min(Float.MAX_VALUE,c)));
        }
        return new Cloud(field.dimension(),field.publishedAt(),cells);
    }
    @Override public Type<Cloud> type(){return TYPE;}
    public int payloadBytes(){
        int n=dimension.getBytes(StandardCharsets.UTF_8).length;
        return (n<128?1:2)+n+10+12*tiles.size();
    }
    private void write(ByteBuf out){
        Utf8String.write(out,dimension,256);out.writeLong(step).writeShort(tiles.size());
        for(Cell cell:tiles)out.writeInt(cell.x).writeInt(cell.z).writeFloat(cell.value);
    }
    private static Cloud read(ByteBuf in){
        String dim=Utf8String.read(in,256);long time=in.readLong();int n=in.readUnsignedShort();
        if(n>MAX || in.readableBytes()<n*12)throw new IllegalArgumentException("invalid cloud size");
        var cells=new ArrayList<Cell>(n);
        for(int i=0;i<n;i++)cells.add(new Cell(in.readInt(),in.readInt(),in.readFloat()));
        return new Cloud(dim,time,cells);
    }
}
