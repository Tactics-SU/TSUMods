package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.network.PacketDistributor;
import tsu.geology.*;
import static tsu.geology.mod.Probe.*;

/** Server thread. One pending sample per operator, with a round-robin budget per server. */
final class Survey {
    private final Set<ServerPlayer> active=Collections.newSetFromMap(new WeakHashMap<>());
    private final ArrayDeque<Job> jobs=new ArrayDeque<>();
    private final Set<ServerPlayer> initialized=Collections.newSetFromMap(new WeakHashMap<>());
    void clear(){active.clear();initialized.clear();jobs.clear();}
    int toggle(ServerPlayer p){
        boolean on=active.add(p);if(!on)active.remove(p);
        jobs.removeIf(j->j.player==p);
        PacketDistributor.sendToPlayer(p,Probe.toggle(on));
        p.sendSystemMessage(Component.literal("Геология: диагностика "+(on?"включена · ПКМ молотком в обычном мире":"выключена")));
        return 1;
    }
    Job begin(Player player,BlockPos pos,Map<String,Block[]> ores,WorldPlan plan){
        if(!(player instanceof ServerPlayer p)||!allowed(p)||(plan==null&&GS.deep==null))return null;
        if(ores.size()>250||ores.keySet().stream().anyMatch(s->s.length()>64))return null;
        jobs.removeIf(j->j.player==p);
        var j=new Job(p,pos,ores,plan);jobs.add(j);return j;
    }
    boolean allowed(Player player){return player instanceof ServerPlayer p&&active.contains(p)&&p.hasPermissions(2)&&p.level().dimension()==Level.OVERWORLD;}
    // Optional server JVM property for local operator QA; never grants permission.
    private static final String QA_PLAYER=System.getProperty("tsugeology.qaPlayer", "");
    static boolean autoDebug(String name,boolean operator,boolean overworld){
        return operator && overworld && !QA_PLAYER.isBlank() && QA_PLAYER.equalsIgnoreCase(name);
    }
    void tick(net.minecraft.server.MinecraftServer server){
        for(var p:server.getPlayerList().getPlayers()){
            if(p.isRemoved()||!autoDebug(p.getGameProfile().getName(),p.hasPermissions(2),p.level().dimension()==Level.OVERWORLD)){
                initialized.remove(p);continue;
            }
            if(p.tickCount>=10&&initialized.add(p)&&active.add(p))
                PacketDistributor.sendToPlayer(p,Probe.toggle(true));
        }
        active.removeIf(p->{
            if(p.isRemoved())return true;
            if(allowed(p))return false;
            PacketDistributor.sendToPlayer(p,Probe.toggle(false));return true;
        });
        int turns=Math.min(4,jobs.size());
        for(int i=0;i<turns;i++){
            var j=jobs.remove();var p=j.player;
            if(p.isRemoved()||p.level().dimension()!=Level.OVERWORLD||!active.contains(p))continue;
            if(j.advance(64))PacketDistributor.sendToPlayer(p,j.probe);else jobs.add(j);
        }
    }
    static final class Job {
        final ServerPlayer player;final Probe probe;
        final Map<Block,Integer> palette=new IdentityHashMap<>();
        final List<Region.Deposit> deposits;int cursor;
        final List<DeepModel.Site> sites;
        Job(ServerPlayer p,BlockPos b,Map<String,Block[]> ores,WorldPlan plan){
            player=p;probe=new Probe(true,b.getX(),b.getY(),b.getZ(),List.copyOf(ores.keySet()),new byte[SIZE],new byte[SIZE]);
            int code=ORE;for(var pair:ores.values()){for(var block:pair)palette.put(block,code);code++;}
            int pad=WorldPlan.MAX_SIDE/2+R;
            sites=GS.deep!=null&&GS.deep.bodies()?GS.deep.model.query(b.getX()-R,b.getZ()-R,b.getX()+R+1,b.getZ()+R+1):List.of();
            deposits=plan==null?List.of():plan.query(probe.x()-pad,probe.z()-pad,probe.x()+pad+1,probe.z()+pad+1);
        }
        void record(BlockPos b,BlockState s){
            Integer ore=palette.get(s.getBlock());
            int code=ore!=null?ore:s.isAir()?AIR:!s.getFluidState().isEmpty()?FLUID:
                s.is(BlockTags.DIRT)||s.is(BlockTags.SAND)?SOIL:s.is(BlockTags.STONE_ORE_REPLACEABLES)||s.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)?STONE:OTHER;
            probe.cells()[index(b.getX()-probe.x(),b.getY()-probe.y(),b.getZ()-probe.z())]=(byte)code;
        }
        boolean advance(int budget){
            var level=player.serverLevel();var at=new BlockPos.MutableBlockPos();
            for(;cursor<AREA&&budget-->0;cursor++){
                int dx=cursor%SIDE-R,dz=cursor/SIDE-R,x=probe.x()+dx,z=probe.z()+dz;
                var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);if(chunk==null)continue;
                for(int dy=-DOWN;dy< -R;dy++){
                    at.set(x,probe.y()+dy,z);if(!level.isOutsideBuildHeight(at))record(at,chunk.getBlockState(at));
                }
                if(GS.deep!=null){
                    var model=GS.deep.model;
                    if(model.allowed(x>>4,z>>4))for(var site:sites){
                        var body=model.lens(site).body(x,z);
                        for(int dy=-DOWN;dy<=R;dy++)if(body.contains(probe.y()+dy))probe.model()[index(dx,dy,dz)]=1;
                    }
                    continue;
                }
                int surface=chunk.getHeight(Heightmap.Types.OCEAN_FLOOR,x&15,z&15);
                var column=new Geology.Column(){public int surface(){return surface;}public int floor(){return level.getMinBuildHeight();}public boolean replaceable(int y){return true;}};
                for(var d:deposits){
                    var geo=new Geology(d.family().profile(d.seed()),Starter.is(d));
                    var body=geo.body(x-d.x(),z-d.z(),column);
                    for(int dy=-DOWN;dy<=R;dy++)if(body.contains(probe.y()+dy))probe.model()[index(dx,dy,dz)]=1;
                }
            }
            return cursor==AREA;
        }
    }
}
