package tsu.geology.mod;

import java.util.*;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import tsu.geology.mod.api.*;
import static tsu.geology.mod.api.ExcavationPlan.Status.*;

/** Internal bridge for the API subpackage. One instance per request, no shared cache. */
public final class ExcavationSurvey {
    private static final ExcavationPlan FAILED=new ExcavationPlan(UNAVAILABLE,List.of());
    private final Supplier<FieldStore> lookup;
    private FieldStore store;
    private final Map<UUID,CoreSample> samples=new HashMap<>();
    private final Map<UUID,CoreSample> wells=new TreeMap<>();
    private final Set<UUID> registered=new HashSet<>();
    private record Source(UUID station,long base){}
    private record Ref(Source source,boolean fine){}
    private record Sheet(CompoundTag gp,int index,long time,UUID ref){}
    private final Map<UUID,Ref> references=new HashMap<>();
    private final Map<Source,List<Sheet>> groups=new HashMap<>();
    private final Map<Source,byte[]> legacy=new HashMap<>();
    private final ZoneEstimate estimate=new ZoneEstimate();
    private boolean failed;

    ExcavationSurvey(Supplier<FieldStore> lookup){this.lookup=lookup;}
    public static ExcavationPlan estimate(ServerPlayer player,List<ItemStack> presented){
        if(player==null||presented==null)return FAILED;
        var server=player.getServer();
        if(server==null||!server.isSameThread()||player.serverLevel().dimension()!=Level.OVERWORLD)return FAILED;
        var survey=new ExcavationSurvey(()->FieldStore.existing(player.serverLevel()));
        for(var stack:presented){
            if(stack==null)return FAILED;
            if(stack.isEmpty())continue;
            if(stack.getItem() instanceof CoreBox)survey.core(CoreSample.read(stack).orElse(null));
            else if(stack.getItem() instanceof GpItem)
                survey.instrument(stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag());
            if(survey.failed)return FAILED;
        }
        return survey.finish();
    }
    private FieldStore archive(){if(store==null)store=lookup.get();return store;}
    private static final Comparator<CoreSample> LATEST=Comparator.comparingInt(CoreSample::lastDepth)
        .thenComparing(CoreSample::bottom).thenComparingLong(CoreSample::time).thenComparing(CoreSample::sample);
    void core(CoreSample sample){
        if(sample==null||sample.collar().getY()>319||sample.collar().getY()-sample.lastDepth() < -64){failed=true;return;}
        var prior=samples.putIfAbsent(sample.sample(),sample);
        if(prior!=null){if(!prior.equals(sample))failed=true;return;}
        var old=wells.get(sample.well());
        if(old!=null&&!old.collar().equals(sample.collar())){failed=true;return;}
        if(old==null||LATEST.compare(sample,old)>0)wells.put(sample.well(),sample);
    }
    void instrument(CompoundTag gp){if(!failed&&!read(gp))failed=true;}
    private boolean read(CompoundTag gp){
        // A GP with only registered cores legitimately has no gpVersion or gpArchive.
        if(gp.contains("gpCores")){
            var cores=gp.getList("gpCores",Tag.TAG_COMPOUND);
            if(gp.get("gpCores")!=cores||cores.size()>FieldStore.CORE_LIMIT)return false;
            for(int i=0;i<cores.size();i++){
                var entry=cores.getCompound(i);if(!entry.hasUUID("sample"))return false;
                var id=entry.getUUID("sample");if(!registered.add(id))continue;
                if(archive()==null)return false;
                core(store.observation(gp,i,id));if(failed)return false;
            }
        }
        if(!gp.contains("gpVersion")){
            if(gp.contains("gpArchive"))return false;
            if(!gp.contains("gpSheet"))return !gp.contains("gpStation")&&!gp.contains("gpBase");
            var pages=Archive.read(gp);if(pages.size()!=1)return false;
            var page=pages.getFirst();var key=new Source(page.id(),page.base());
            var prior=legacy.putIfAbsent(key,page.cells());
            if(prior!=null)for(int i=0;i<prior.length;i++){
                byte b=page.cells()[i];if(b==Byte.MIN_VALUE)continue;
                if(prior[i]!=Byte.MIN_VALUE&&prior[i]!=b)return false;
                prior[i]=b;
            }
            groups.computeIfAbsent(key,k->new ArrayList<>());return true;
        }
        if(!gp.contains("gpVersion",Tag.TAG_INT)||gp.getInt("gpVersion")!=Archive.VERSION||gp.contains("gpSheet"))return false;
        var pages=gp.getList("gpArchive",Tag.TAG_COMPOUND);
        if(pages.isEmpty()||pages.size()>Archive.LIMIT)return false;
        var seen=new HashSet<Source>();
        for(int i=0;i<pages.size();i++){
            var page=pages.getCompound(i);
            if(!page.hasUUID("id")||!page.hasUUID("ref")||!page.contains("base",Tag.TAG_LONG)||!page.contains("tick",Tag.TAG_LONG)
                    ||page.contains("detail32")&&(!page.contains("detail32",Tag.TAG_BYTE)||page.getByte("detail32")!=1))return false;
            var source=new Source(page.getUUID("id"),page.getLong("base"));if(!seen.add(source))return false;
            var id=page.getUUID("ref");var ref=new Ref(source,page.getBoolean("detail32"));
            var previous=references.putIfAbsent(id,ref);if(previous!=null&&!previous.equals(ref))return false;
            groups.computeIfAbsent(source,k->new ArrayList<>()).add(new Sheet(gp,i,page.getLong("tick"),id));
        }
        return true;
    }
    private boolean observe(long base,byte[] overview,byte[] detail){
        var pos=BlockPos.of(base);if(pos.getY() < -64||pos.getY()>319)return false;
        estimate.observe(pos,overview,detail);return true;
    }
    private static byte[] fillGaps(byte[] newest,byte[] older){
        if(newest==null)return older;
        for(int i=0;i<newest.length;i++)if(newest[i]==Byte.MIN_VALUE)newest[i]=older[i];
        return newest;
    }
    ExcavationPlan finish(){
        if(failed||!references.isEmpty()&&archive()==null)return FAILED;
        // Decode one station at a time. Even a superseded reference must be readable.
        for(var group:groups.entrySet()){
            var sheets=group.getValue();sheets.sort(Comparator.comparingLong(Sheet::time).thenComparing(Sheet::ref).reversed());
            var ids=new HashSet<UUID>();byte[] overview=null,detail=null;
            for(var sheet:sheets){
                if(!ids.add(sheet.ref))continue;
                var raw=store.at(sheet.gp,sheet.index);if(raw==null)return FAILED;
                overview=fillGaps(overview,raw);
                if(references.get(sheet.ref).fine){
                    var fine=store.detail(sheet.gp.getList("gpArchive",10).getCompound(sheet.index));if(fine==null)return FAILED;
                    detail=fillGaps(detail,fine);
                }
            }
            var old=legacy.get(group.getKey());if(old!=null)overview=fillGaps(overview,old);
            if(!observe(group.getKey().base,overview,detail))return FAILED;
        }
        return estimate.plan(wells.values());
    }
}
