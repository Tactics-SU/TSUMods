package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadHandler;

/** A round-robin queue, confined to the server thread. Never retain chunks between turns. */
final class FieldSearch {
    static volatile IPayloadHandler<Signal> receiver=(s,c)->{};
    private final Map<Block,double[]> rocks=new IdentityHashMap<>();
    private final Map<ServerPlayer,Job> pending=new LinkedHashMap<>();
    private final Map<ServerPlayer,Integer> controls=new WeakHashMap<>();
    void clear(){pending.clear();rocks.clear();controls.clear();}
    void configure(Map<String,Block[]> ores,Properties profile){
        clear();
        ores.forEach((id,pair)->{
            var v=Arrays.stream(profile.getProperty(id,"0,0,0").split(",")).mapToDouble(Double::parseDouble).toArray();
            if(v.length!=3||!Arrays.stream(v).allMatch(Double::isFinite))throw new IllegalArgumentException("exploration.properties: "+id);
            for(var block:pair)rocks.put(block,v);
        });
    }
    static ItemStack held(Player p){
        if(p.getMainHandItem().getItem() instanceof GpItem)return p.getMainHandItem();
        return p.getOffhandItem().getItem() instanceof GpItem?p.getOffhandItem():ItemStack.EMPTY;
    }
    static ItemStack active(Player p){
        var hand=held(p);if(!hand.isEmpty())return hand;
        for(var s:p.getInventory().items)if(s.getItem() instanceof GpItem&&GpItem.inventory(s)&&GpItem.charge(s)>0&&GpItem.target(s)<0)return s;
        return ItemStack.EMPTY;
    }
    void control(Player who,int action){
        if(!(who instanceof ServerPlayer p)||action<0||action==1||action>5||p.isSpectator())return;
        var stack=held(p);if(stack.isEmpty())return;
        Integer last=controls.get(p);if(last!=null&&p.tickCount-last<2)return;
        controls.put(p,p.tickCount);GpItem.control(stack,action);pending.remove(p);
    }
    private boolean eligible(ServerPlayer p){return p.isAlive()&&!p.isRemoved()&&!p.isSpectator()&&p.level().dimension()==Level.OVERWORLD;}
    void tick(MinecraftServer server){
        if(rocks.isEmpty())return;
        for(var p:server.getPlayerList().getPlayers()){
            if(!eligible(p)||pending.containsKey(p)||p.tickCount%4!=0)continue;
            var stack=active(p);
            if(stack.isEmpty()||GpItem.charge(stack)==0)continue;
            if(GpItem.target(stack)>=0){
                if(p.tickCount%20==0)GpItem.charge(stack,GpItem.charge(stack)-1);
            }else pending.put(p,new Job(stack,p.blockPosition()));
        }
        int sections=160,reads=16;
        while(!pending.isEmpty()&&sections-->0&&reads>0){
            var it=pending.entrySet().iterator();var entry=it.next();var p=entry.getKey();var job=entry.getValue();it.remove();
            if(!eligible(p)||active(p)!=job.stack||GpItem.target(job.stack)>=0||!p.blockPosition().closerThan(job.at,5))continue;
            if(job.section(p))reads--;
            if(job.cursor<125){pending.put(p,job);continue;}
            int energy=GpItem.charge(job.stack);if(energy==0||GpItem.mode(job.stack)!=job.sum.mode)continue;
            GpItem.charge(job.stack,energy-1); // One sweep, even in ANY.
            PacketDistributor.sendToPlayer(p,job.sum.result(job.complete));
        }
    }
    private final class Job {
        final ItemStack stack;final BlockPos at;final Moment.Reading sum;
        int cursor;boolean complete=true;
        Job(ItemStack s,BlockPos pos){stack=s;at=pos;sum=new Moment.Reading(GpItem.mode(s));}
        boolean section(ServerPlayer p){
            int i=cursor++,cx=(at.getX()>>4)+i%5-2,cz=(at.getZ()>>4)+i/5%5-2,sy=(at.getY()>>4)+i/25-2;
            int x0=cx*16-at.getX(),y0=sy*16-at.getY(),z0=cz*16-at.getZ();
            if(!Moment.intersects(x0,y0,z0))return false;
            var level=p.serverLevel();int index=level.getSectionIndexFromSectionY(sy);
            if(index<0||index>=level.getSectionsCount())return false;
            var chunk=level.getChunkSource().getChunkNow(cx,cz);
            if(chunk==null){complete=false;return false;}
            var section=chunk.getSection(index);
            if(section.hasOnlyAir()||!section.maybeHas(s->rocks.containsKey(s.getBlock())))return false;
            for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
                int dx=x0+x,dy=y0+y,dz=z0+z;
                if(dx*dx+dy*dy+dz*dz>=1024)continue;
                var rock=rocks.get(section.getBlockState(x,y,z).getBlock());
                if(rock!=null)sum.add(dx,dy,dz,rock);
            }
            return true;
        }
    }
}
