package tsu.geology.mod;

import java.util.*;
import net.minecraft.nbt.*;
import net.neoforged.neoforge.network.PacketDistributor;
import tsu.geology.mod.api.CoreSample;

/** Connection-local cache of immutable deliveries. Never show a sample from a different GP. */
final class CoreRecords {
    private static final Map<UUID,CoreSample> cache=new LinkedHashMap<>(128,.75f,true);
    private static final Map<UUID,Long> pending=new HashMap<>();
    private static long retry;
    static void reset(){cache.clear();pending.clear();retry=System.nanoTime();}
    static void receive(CompoundTag t){
        CoreCodec.decode(t).ifPresent(c->{
            if(pending.remove(c.sample())==null)return;
            cache.put(c.sample(),c);if(cache.size()>128)cache.remove(cache.keySet().iterator().next());
        });
    }
    static List<CoreSample> history(CompoundTag tag){
        var all=new ArrayList<CoreSample>();var refs=tag.getList("gpCores",10);
        if(refs.size()>FieldStore.CORE_LIMIT)return List.of();
        long now=System.nanoTime();pending.entrySet().removeIf(e->now-e.getValue()>2_000_000_000L);
        for(int i=0;i<refs.size();i++){
            var ref=refs.getCompound(i);if(!ref.hasUUID("sample"))continue;
            var id=ref.getUUID("sample");var c=cache.get(id);
            if(c!=null)all.add(c);
            else if(now>=retry&&!pending.containsKey(id)){
                pending.put(id,now);retry=now+120_000_000L;
                PacketDistributor.sendToServer(new StationNet.Action(11,i,id));
            }
        }
        return all;
    }
    static List<CoreSample> collapse(List<CoreSample> history){
        var wells=new LinkedHashMap<UUID,CoreSample>();
        for(var c:history)wells.merge(c.well(),c,(a,b)->a.lastDepth()>b.lastDepth()||a.lastDepth()==b.lastDepth()&&a.bottom()?a:b);
        return List.copyOf(wells.values());
    }
    static List<CoreSample> latest(CompoundTag tag){return collapse(history(tag));}
}
