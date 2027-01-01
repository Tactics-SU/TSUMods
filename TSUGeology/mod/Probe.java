package tsu.geology.mod;

import io.netty.buffer.ByteBuf;
import java.util.*;
import net.minecraft.network.Utf8String;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** A private Overworld sample. The upper 21 layers are the original hammer reading. */
record Probe(boolean enabled,int x,int y,int z,List<String> ores,byte[] cells,byte[] model) implements CustomPacketPayload {
    static final int R=10, SIDE=2*R+1, AREA=SIDE*SIDE, VOLUME=AREA*SIDE, DOWN=32, SIZE=AREA*(DOWN+R+1);
    static final int UNKNOWN=0,AIR=1,STONE=2,SOIL=3,FLUID=4,OTHER=5,ORE=6;
    static final Type<Probe> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsugeology","probe"));
    static final StreamCodec<ByteBuf,Probe> CODEC=StreamCodec.ofMember(Probe::write,Probe::read);
    public Type<Probe> type(){return TYPE;}
    static Probe toggle(boolean on){return new Probe(on,0,0,0,List.of(),new byte[0],new byte[0]);}
    static int index(int dx,int dy,int dz){return (dy+DOWN)*AREA+(dz+R)*SIDE+dx+R;}
    int cell(int dx,int dy,int dz){return cells[index(dx,dy,dz)]&255;}
    boolean planned(int dx,int dy,int dz){return model[index(dx,dy,dz)]!=0;}
    String column(){
        for(int depth=0;depth<=DOWN;depth++){
            int c=cell(0,-depth,0);
            if(c==UNKNOWN)return "Столбец удара: неполные данные";
            if(c>=ORE)return "Столбец удара: "+ores.get(c-ORE)+" ↓"+depth+" (Y="+(y-depth)+")"+(depth>R?" · ниже пробы":" · в пробе");
        }
        return "Столбец удара: до −32 нет руды";
    }
    String summary(){
        int[] counts=new int[ores.size()];int missing=0,rock=0;
        for(int i=SIZE-VOLUME;i<SIZE;i++){
            int c=cells[i]&255;
            if(c==UNKNOWN)missing++;else if(c==STONE)rock++;else if(c>=ORE)counts[c-ORE]++;
        }
        var text=new StringBuilder("Проба "+(VOLUME-missing)+"/"+VOLUME+" · порода "+rock);
        for(int i=0;i<counts.length;i++)text.append("  ").append(ores.get(i)).append(":").append(counts[i]);
        return text.toString();
    }
    void write(ByteBuf b){
        b.writeBoolean(enabled).writeBoolean(cells.length!=0);
        if(cells.length==0)return;
        b.writeInt(x).writeInt(y).writeInt(z).writeByte(ores.size());
        for(String id:ores)Utf8String.write(b,id,64);
        b.writeBytes(cells).writeBytes(model);
    }
    static Probe read(ByteBuf b){
        boolean on=b.readBoolean();if(!b.readBoolean())return toggle(on);
        int x=b.readInt(),y=b.readInt(),z=b.readInt(),n=b.readUnsignedByte();
        var ids=new ArrayList<String>();for(int i=0;i<n;i++)ids.add(Utf8String.read(b,64));
        byte[] cells=new byte[SIZE],model=new byte[SIZE];b.readBytes(cells).readBytes(model);
        for(byte c:cells)if((c&255)>=ORE+n)throw new IllegalArgumentException("probe palette");
        return new Probe(on,x,y,z,List.copyOf(ids),cells,model);
    }
}
