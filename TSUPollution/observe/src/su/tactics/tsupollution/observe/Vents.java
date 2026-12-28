package su.tactics.tsupollution.observe;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import su.tactics.tsupollution.Ventilation;
import su.tactics.tsupollution.api.PollutionAPI.Exhaust;
import su.tactics.tsupollution.api.PollutionAPI.Status;
import static su.tactics.tsupollution.Ventilation.*;

/** Optional, read-only AC adapter. Values never hold a world reference. */
final class Vents {
    private static final Direction[] FACES={Direction.DOWN,Direction.UP,Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST};
    private static final Map<ServerLevel,Vents> active=new WeakHashMap<>();
    private static boolean enabled;
    private final Ventilation graph;
    private final LinkedHashMap<Exit,Signal> signals=new LinkedHashMap<>();
    Vents(int[] saved){graph=Ventilation.restore(saved);}
    int[] snapshot(){return graph.snapshot();}
    static void install() {
        enabled=true;
        NeoForge.EVENT_BUS.addListener(Vents::change);
        NeoForge.EVENT_BUS.addListener(Vents::unload);
    }
    private static void change(BlockEvent.NeighborNotifyEvent event) {
        if(event.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()) {
            var v=active.get(level);
            if(v!=null)v.graph.invalidate(pos(event.getPos()));
        }
    }
    private static void unload(ChunkEvent.Unload event) {
        if(event.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()) {
            var v=active.get(level);
            if(v!=null)v.graph.clearCache();
        }
    }
    private static Pos pos(BlockPos p){return new Pos(p.getX(),p.getY(),p.getZ());}
    private static BlockPos block(Pos p){return new BlockPos(p.x(),p.y(),p.z());}
    private static BlockState loaded(ServerLevel level,Pos p) {
        var chunk=level.getChunkSource().getChunkNow(p.x()>>4,p.z()>>4);
        return chunk==null?null:chunk.getBlockState(block(p));
    }
    // Decode the public block-state vocabulary, not particle counters or the AC tile cache.
    private static Node node(ServerLevel level,Pos p) {
        BlockState s=loaded(level,p);
        if(s==null)return UNKNOWN;
        if(s.isAir())return AIR;
        var id=BuiltInRegistries.BLOCK.getKey(s.getBlock());
        if(!id.getNamespace().equals("adchimneys") || !s.getFluidState().isEmpty())return CLOSED;
        String name=id.getPath();
        if(name.endsWith("_pump"))return s.getOptionalValue(BlockStateProperties.LIT).orElse(false)?new Node(Kind.PUMP,ALL):CLOSED;
        if(name.endsWith("_vent"))return new Node(Kind.VENT,ALL ^ (1<<UP));
        boolean duct=name.equals("duct");
        if(!duct && !name.endsWith("_chimney"))return CLOSED; // Pump Pipe is not a Duct.
        int mask=duct?0:3;
        for(int i=duct?0:2;i<FACES.length;i++) {
            var key=s.getBlock().getStateDefinition().getProperty(FACES[i].getName());
            if(key==null || !(s.getValue(key) instanceof StringRepresentable side))continue;
            String value=side.getSerializedName();
            if(value.equals("normal") || duct && value.equals("rimmed"))mask|=1<<i;
        }
        return new Node(duct?Kind.DUCT:Kind.STACK,mask);
    }
    List<Exit> route(ServerLevel level,BlockPos source,long tick) {
        if(!enabled)return List.of();
        active.putIfAbsent(level,this);
        return graph.route(pos(source.above()),tick,p->node(level,p)).exits();
    }
    private static final class Signal {
        final double[] doses=new double[20];
        long last;
        BlockState state;
        void add(long tick,double dose,BlockState next) {
            if(next!=state || tick-last>=20)Arrays.fill(doses,0);
            else for(long t=last+1;t<=tick;t++)doses[(int)(t%20)]=0;
            last=tick;state=next;doses[(int)(tick%20)]+=dose;
        }
        double recent(long now) {
            double sum=0;
            for(int i=0;i<20 && i<=now;i++)sum+=now-i<=last?doses[(int)((now-i)%20)]:0;
            return sum;
        }
    }
    void record(ServerLevel level,Exit exit,double dose,long tick) {
        var s=signals.remove(exit);
        if(s==null)s=new Signal();
        s.add(tick,dose,loaded(level,exit.target()));
        signals.put(exit,s);
        if(signals.size()>4096)signals.pollFirstEntry();
    }
    List<Exhaust> exhausts(ServerLevel level,int cx,int cz,long now) {
        var result=new ArrayList<Exhaust>();
        for(var entry:signals.entrySet()) {
            Exit e=entry.getKey();Pos p=e.target();Signal s=entry.getValue();
            long age=Math.max(0,now-s.last);
            if(age>100 || (p.x()>>4)!=cx || (p.z()>>4)!=cz)continue;
            var state=loaded(level,p);var gap=loaded(level,p.step(e.face()));
            Status status=state==null || gap==null ? Status.UNKNOWN :
                age>=20 || state!=s.state || !gap.isAir() ? Status.STALE : Status.ACTIVE;
            result.add(new Exhaust(block(p),FACES[e.face()],e.leak(),s.recent(Math.max(now,s.last)),age,status));
        }
        return List.copyOf(result);
    }
}
