package tsu.geology.mod;

import io.netty.buffer.ByteBuf;
import java.util.*;
import net.minecraft.network.Utf8String;
import tsu.geology.*;

/** Synthetic column for comparisons only. No chunk access or transmission of seeds. */
record AtlasData(List<Province> sites,short[] grid,List<Field> fields) {
    static final int GRID=48,MAX_PIXELS=65536;
    static final Geology.Column REF=new Geology.Column(){public int surface(){return 64;}public int floor(){return -60;}public boolean replaceable(int y){return true;}};
    record Province(String name,int color,String districts){}
    record Field(int x,int z,int radius,String district,boolean start,String mix,int n,byte[] pixels){
        int value(int i,int j,int layer){return pixels[3*(i+j*n)+layer]&255;}
        boolean inside(int i,int j){return i>=0&&j>=0&&i<n&&j<n&&value(i,j,1)>0;}
    }
    static AtlasData sample(WorldPlan plan,MapSheet.View v,List<Region.Deposit> deposits){
        var keys=new LinkedHashMap<Region.Site,Integer>();var grid=new short[GRID*GRID];
        for(int j=0;j<GRID;j++)for(int i=0;i<GRID;i++){
            var site=plan.region.province(v.x()-v.rx()+(2*i+1)*v.rx()/GRID,v.z()-v.rz()+(2*j+1)*v.rz()/GRID);
            grid[i+j*GRID]=keys.computeIfAbsent(site,s->keys.size()).shortValue();
        }
        var sites=keys.keySet().stream().map(s->{
            var weights=s.type().districts();var labels=new StringJoiner(" ");
            for(int i=0;i<weights.ids().size();i++)labels.add(weights.ids().get(i)+":"+weights.values().get(i));
            return new Province(s.type().name(),s.type().rgb(),cut(labels.toString()));
        }).toList();
        int span=Math.max(v.rx(),v.rz());
        int lod=span>4096?6:span>2048?12:span>1024?24:48;
        int cap=Math.min(lod,(int)Math.sqrt(MAX_PIXELS/Math.max(1,deposits.size())));
        var fields=new ArrayList<Field>();
        for(var d:deposits){
            var f=d.family();var a=d.area();boolean start=Starter.is(d);
            var geo=new Geology(f.profile(d.seed()),start);
            int n=Math.min(cap,Math.max(f.width(),f.length()));byte[] pixels=new byte[3*n*n];
            for(int j=0;j<n;j++)for(int i=0;i<n;i++){
                int x=(2*i+1)*f.width()/(2*n)-f.width()/2,z=(2*j+1)*f.length()/(2*n)-f.length()/2;
                var b=geo.body(x,z,REF);if(b.bottom()>b.top())continue;
                int k=3*(i+j*n);pixels[k]=(byte)(64-b.top());pixels[k+1]=(byte)(1+b.top()-b.bottom());
                pixels[k+2]=(byte)Math.round(50*(geo.probability(b.top(),REF)+geo.probability(b.bottom(),REF)));
            }
            var mix=new StringJoiner(" ");var weights=f.ores();
            for(int i=0;i<weights.ids().size();i++)mix.add(weights.ids().get(i)+" "+Math.round(100.0*weights.values().get(i)/weights.total())+"%");
            fields.add(new Field(a.x(),a.z(),a.type().radius(),cut(a.type().name()),start,cut(mix.toString()),n,pixels));
        }
        return new AtlasData(sites,grid,List.copyOf(fields));
    }
    private static String cut(String s){return s.substring(0,Math.min(64,s.length()));}
    void write(ByteBuf b){
        b.writeShort(sites.size());for(var s:sites){Utf8String.write(b,cut(s.name()),64);b.writeInt(s.color());Utf8String.write(b,s.districts(),64);}
        for(short index:grid)b.writeShort(index);
        for(var f:fields){
            b.writeInt(f.x()).writeInt(f.z()).writeInt(f.radius()).writeBoolean(f.start());
            Utf8String.write(b,f.district(),64);Utf8String.write(b,f.mix(),64);b.writeByte(f.n()).writeBytes(f.pixels());
        }
    }
    static AtlasData read(ByteBuf b,int count){
        int size=b.readUnsignedShort();if(size>GRID*GRID)throw new IllegalArgumentException();
        var sites=new ArrayList<Province>();for(int i=0;i<size;i++)sites.add(new Province(Utf8String.read(b,64),b.readInt(),Utf8String.read(b,64)));
        var grid=new short[GRID*GRID];for(int i=0;i<grid.length;i++){grid[i]=b.readShort();if(grid[i]<0||grid[i]>=size)throw new IllegalArgumentException();}
        int budget=MAX_PIXELS;var fields=new ArrayList<Field>();
        for(int i=0;i<count;i++){
            int x=b.readInt(),z=b.readInt(),r=b.readInt();boolean start=b.readBoolean();String name=Utf8String.read(b,64),mix=Utf8String.read(b,64);
            int n=b.readUnsignedByte();if(n<1||n>48||(budget-=n*n)<0)throw new IllegalArgumentException();
            var pixels=new byte[n*n*3];b.readBytes(pixels);fields.add(new Field(x,z,r,name,start,mix,n,pixels));
        }
        return new AtlasData(List.copyOf(sites),grid,List.copyOf(fields));
    }
}
