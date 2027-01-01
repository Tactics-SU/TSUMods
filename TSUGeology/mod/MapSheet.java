package tsu.geology.mod;

import io.netty.buffer.ByteBuf;
import java.util.*;
import net.minecraft.network.Utf8String;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import tsu.geology.*;
import tsu.geology.mod.api.DepositMark;

/** Pilot map: one bounded snapshot. Never serialize the plan, seeds or block data. */
record MapSheet(View view,List<DepositMark> marks,boolean truncated,AtlasData atlas) implements CustomPacketPayload {
    static final int LIMIT=2048; // max 45 x 45 DEEP slots, atlas pixel budget unchanged
    static final Type<MapSheet> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsugeology","sheet"));
    static final StreamCodec<ByteBuf,MapSheet> CODEC=StreamCodec.ofMember(MapSheet::write,MapSheet::read);
    public Type<MapSheet> type(){return TYPE;}
    MapSheet {marks=List.copyOf(marks);if(marks.size()>LIMIT)throw new IllegalArgumentException();}

    record View(int x,int z,int rx,int rz) implements CustomPacketPayload {
        static final Type<View> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("tsugeology","view"));
        static final StreamCodec<ByteBuf,View> CODEC=StreamCodec.ofMember(View::write,View::read);
        public Type<View> type(){return TYPE;}
        View {
            if(Math.abs((long)x)>30000000 || Math.abs((long)z)>30000000 || rx<1 || rz<1 || rx>8192 || rz>8192)
                throw new IllegalArgumentException("map bounds");
        }
        boolean covers(View v){return Math.abs(x-v.x)+v.rx<=rx && Math.abs(z-v.z)+v.rz<=rz;}
        View padded(){return new View(x,z,Math.min(8192,rx+512),Math.min(8192,rz+512));}
        void write(ByteBuf b){b.writeInt(x).writeInt(z).writeInt(rx).writeInt(rz);}
        static View read(ByteBuf b){return new View(b.readInt(),b.readInt(),b.readInt(),b.readInt());}
    }
    static MapSheet sample(WorldPlan copy,View v){
        int dx=v.rx+WorldPlan.MAX_SIDE/2,dz=v.rz+WorldPlan.MAX_SIDE/2;
        var out=new ArrayList<DepositMark>();var deposits=new ArrayList<Region.Deposit>();boolean overflow=false;
        for(var d:copy.query(v.x-dx,v.z-dz,v.x+dx+1,v.z+dz+1)){
            var f=d.family();
            if(Math.abs(d.x()-v.x)>v.rx+f.width()/2 || Math.abs(d.z()-v.z)>v.rz+f.length()/2)continue;
            if(out.size()==1024){overflow=true;break;}
            deposits.add(d);
            var ores=f.ores();int lead=ores.values().indexOf(Collections.max(ores.values()));
            String primary=ores.ids().get(lead);
            var ids=new ArrayList<>(ores.ids());ids.remove(lead);ids.addFirst(primary);
            String label=String.join("/",ids);
            out.add(new DepositMark(d.x(),d.z(),f.width(),f.length(),label.substring(0,Math.min(128,label.length())),Starter.quarry(d)));
        }
        return new MapSheet(v,out,overflow,AtlasData.sample(copy,v,deposits));
    }
    void write(ByteBuf b){
        view.write(b);b.writeBoolean(truncated).writeInt(marks.size());
        for(var m:marks){
            b.writeInt(m.x()).writeInt(m.z()).writeInt(m.width()).writeInt(m.length()).writeBoolean(m.quarry());
            Utf8String.write(b,m.resources(),128);
        }
        atlas.write(b);
    }
    static MapSheet read(ByteBuf b){
        var v=View.read(b);boolean truncated=b.readBoolean();int n=b.readInt();
        if(n<0||n>LIMIT)throw new IllegalArgumentException("map size");
        var out=new ArrayList<DepositMark>(n);
        for(int i=0;i<n;i++){
            int x=b.readInt(),z=b.readInt(),w=b.readInt(),l=b.readInt();boolean q=b.readBoolean();
            out.add(new DepositMark(x,z,w,l,Utf8String.read(b,128),q));
        }
        return new MapSheet(v,out,truncated,AtlasData.read(b,n));
    }
}
