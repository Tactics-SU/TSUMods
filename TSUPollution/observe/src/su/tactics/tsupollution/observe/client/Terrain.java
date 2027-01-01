package su.tactics.tsupollution.observe.client;

import java.util.LinkedHashSet;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import su.tactics.tsupollution.observe.LandFrame;
import static su.tactics.tsupollution.observe.AirDisplay.*;
import static su.tactics.tsupollution.observe.LandFrame.SIDE;

/** All mutable state belongs to the client thread. Mesh workers read one immutable snapshot. */
public final class Terrain {
    private static volatile Grid grid;
    private static final LinkedHashSet<Long> dirty=new LinkedHashSet<>();
    private static ClientLevel level;
    private static MapFrame previous;
    private static LandFrame land,applied;
    private static int ttl,poll;
    private static boolean water,plants;
    static BooleanSupplier mapOpen=()->false;
    static LandFrame land(){return land;}
    static void install(){
        NeoForge.EVENT_BUS.register(Terrain.class);
        LandFrame.receiveWith((frame,ctx)->{
            var mc=Minecraft.getInstance();
            if(mc.getConnection()!=ctx.listener()||level==null||level!=mc.level||!wanted()
                    ||!level.dimension().location().toString().equals(frame.dimension())
                    ||land!=null&&land.step()>frame.step())return;
            land=frame;ttl=180;
        });
    }
    static boolean wantsLand(boolean master,boolean vegetation,boolean map){return master&&(vegetation||map);}
    private static boolean wanted(){return wantsLand(ECO.get(),PLANTS.get(),mapOpen.getAsBoolean());}
    private static void reset(ClientLevel next){
        level=next;grid=null;dirty.clear();previous=null;land=applied=null;ttl=poll=0;water=plants=false;
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){reset(null);}
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){
        var mc=Minecraft.getInstance();
        if(level!=mc.level)reset(mc.level);
        if(level==null||mc.player==null||mc.isPaused())return;
        boolean enabled=ECO.get();
        if(!enabled&&!plants&&!water&&grid==null&&land==null&&dirty.isEmpty()&&poll==0)return;
        if(!wanted()){land=null;ttl=poll=0;}
        else {
            if(ttl>0&&--ttl==0)land=null;
            if(poll==0){
                var c=mc.getConnection();
                if(c!=null&&c.hasChannel(LandFrame.Poll.TYPE)&&c.hasChannel(LandFrame.TYPE))
                    PacketDistributor.sendToServer(LandFrame.Poll.INSTANCE);
                poll=80;
            }
            poll--;
        }
        boolean w=enabled&&WATER.get(),p=enabled&&PLANTS.get();
        MapFrame air=w?Atmosphere.frame():null;
        LandFrame soil=p?land:null;
        if(previous!=air||applied!=soil||water!=w||plants!=p){
            water=w;plants=p;previous=air;applied=soil;
            var pos=mc.player.chunkPosition();
            var next=Grid.build(pos.x-12,pos.z-12,air,soil);
            mark(grid,next);mark(next,grid);grid=next;
            dirty.removeIf(k->Math.abs(ChunkPos.getX(k)-pos.x)>26||Math.abs(ChunkPos.getZ(k)-pos.z)>26
                    ?!level.hasChunk(ChunkPos.getX(k),ChunkPos.getZ(k)):false);
        }
        // At most one nonempty column per tick, including restoration after disabling.
        for(int i=0;i<8&&!dirty.isEmpty();i++){
            long key=dirty.removeFirst();int x=ChunkPos.getX(key),z=ChunkPos.getZ(key);
            var chunk=level.getChunkSource().getChunkNow(x,z);
            if(chunk==null)continue;
            var sections=chunk.getSections();
            for(int j=0;j<sections.length;j++)if(!sections[j].hasOnlyAir())
                mc.levelRenderer.setSectionDirty(x,level.getSectionYFromSectionIndex(j),z);
            break;
        }
    }
    private static void mark(Grid a,Grid b){
        if(a==null)return;
        for(int j=a.z;j<a.z+SIDE;j++)for(int i=a.x;i<a.x+SIDE;i++){
            int v=a.at(i,j);
            if(v==0||b!=null&&v==b.at(i,j))continue;
            for(int y=j-1;y<=j+1;y++)for(int x=i-1;x<=i+1;x++)dirty.add(ChunkPos.asLong(x,y));
        }
    }
    record Grid(int x,int z,int[] values){
        private int index(int i,int j){return i<x||j<z||i>=x+SIDE||j>=z+SIDE?-1:(j-z)*SIDE+i-x;}
        int at(int i,int j){int k=index(i,j);return k<0?0:values[k];}
        static Grid build(int x,int z,MapFrame air,LandFrame soil){
            var g=new Grid(x,z,new int[SIDE*SIDE]);
            if(air!=null)for(var c:air.tiles()){
                int k=g.index(c.x(),c.z());
                if(k>=0)g.values[k]=(int)Math.round(12.*c.value()/(c.value()+30.));
            }
            if(soil!=null)for(int j=z;j<z+SIDE;j++)for(int i=x;i<x+SIDE;i++){
                var tile=soil.get(i,j);
                if(tile!=null)g.values[g.index(i,j)]|=Math.round(12*tile.damage())<<4;
            }
            for(int v:g.values)if(v!=0)return g;
            return null;
        }
        float sample(int bx,int bz,int shift){
            int i=(bx-8)>>4,j=(bz-8)>>4;
            float u=(((bx-8)&15)+.5f)/16,v=(((bz-8)&15)+.5f)/16;
            return (((at(i,j)>>shift&15)*(1-u)+(at(i+1,j)>>shift&15)*u)*(1-v)
                +((at(i,j+1)>>shift&15)*(1-u)+(at(i+1,j+1)>>shift&15)*u)*v)/12;
        }
    }
    public static int tint(int rgb,BlockPos pos,boolean liquid){
        Grid g=grid;
        if(g==null)return rgb;
        float t=g.sample(pos.getX(),pos.getZ(),liquid?0:4);
        return color(rgb,liquid,t);
    }
    static int color(int rgb,boolean liquid,float t){
        if(t<=0)return rgb;
        // Reach full tint before the near-asymptotic upper water band and the 90% scar.
        float strength=Math.min(1f,1.25f*t);
        if(liquid)return mix(rgb,mix(0x29b972,0x339622,t),strength);
        // Neutral ash, retaining biome luminance differences and texture shading.
        int luma=(54*(rgb>>16&255)+183*(rgb>>8&255)+19*(rgb&255)+128)>>8;
        int ash=Math.round(luma*(1-.30f*t));
        return mix(rgb,ash*0x010101,strength);
    }
    private static int mix(int a,int b,float t){
        int result=a&0xff000000;
        for(int shift=0;shift<=16;shift+=8){int c=a>>shift&255;result|=Math.round(c+((b>>shift&255)-c)*t)<<shift;}
        return result;
    }
    private Terrain(){}
}
