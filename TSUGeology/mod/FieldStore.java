package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Immutable snapshots in the owning save. Items carry ordered references, never live station IDs as lookup keys. */
final class FieldStore extends SavedData {
    private final CompoundTag sheets;
    FieldStore(CompoundTag t){sheets=t;}
    private static final String NAME="tsugeology_fields_v1";
    private static final SavedData.Factory<FieldStore> FACTORY=new SavedData.Factory<>(
        ()->new FieldStore(new CompoundTag()),(t,r)->new FieldStore(t));
    static FieldStore get(ServerLevel l){
        return l.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,NAME);
    }
    static FieldStore existing(ServerLevel overworld){return overworld.getDataStorage().get(FACTORY,NAME);}
    public CompoundTag save(CompoundTag t,HolderLookup.Provider r){return t.merge(sheets);}
    private static String key(CompoundTag ref){return ref.getUUID("ref").toString();}
    byte[] selected(CompoundTag item){
        return at(item,Archive.selected(item,item.getList("gpArchive",Tag.TAG_COMPOUND).size()));
    }
    byte[] at(CompoundTag item,int index){
        if(index<0||index>=Archive.LIMIT)return null;
        if(!item.contains("gpVersion")){
            var old=item.getByteArray("gpSheet");return index==0&&item.hasUUID("gpStation")&&item.contains("gpBase",Tag.TAG_LONG)&&Archive.valid(old)?old:null;
        }
        if(!item.contains("gpVersion",Tag.TAG_INT)||item.getInt("gpVersion")!=Archive.VERSION)return null;
        var pages=item.getList("gpArchive",Tag.TAG_COMPOUND);if(pages.size()>Archive.LIMIT||index>=pages.size())return null;
        var ref=pages.getCompound(index);
        if(!ref.hasUUID("id")||!ref.contains("base",Tag.TAG_LONG))return null;
        if(!ref.hasUUID("ref")||!sheets.contains(key(ref),Tag.TAG_BYTE_ARRAY))return null;
        try{return Archive.unpack(sheets.getByteArray(key(ref)));}catch(IllegalArgumentException ex){return null;}
    }
    CompoundTag expand(CompoundTag item){
        var full=item.copy();
        for(var e:full.getList("gpArchive",Tag.TAG_COMPOUND)){
            var ref=(CompoundTag)e;
            if(ref.hasUUID("ref")){
                ref.putByteArray("data",sheets.getByteArray(key(ref)).clone());ref.remove("ref");
            }
        }
        return full;
    }
    boolean copy(CompoundTag item,UUID id,long base,byte[] data,long time){
        return update(item,id,base,data,time)!=null;
    }
    Archive.Delta update(CompoundTag item,UUID id,long base,byte[] data,long time){
        return update(item,id,base,data,null,time);
    }
    byte[] detail(CompoundTag page){
        if(!page.hasUUID("ref")||!page.getBoolean("detail32"))return null;
        try{return Archive.unpack(sheets.getByteArray("d:"+key(page)),true);}catch(IllegalArgumentException ex){return null;}
    }
    Archive.Delta update(CompoundTag item,UUID id,long base,byte[] data,byte[] fine,long time){
        if(fine!=null&&!Detail.valid(fine))return null;
        var full=expand(item);
        var delta=Archive.update(full,id,base,data,time);if(delta==null)return null;
        var old=item.getList("gpArchive",Tag.TAG_COMPOUND);
        var pages=full.getList("gpArchive",Tag.TAG_COMPOUND);
        int index=full.getInt("gpPage");var previous=old.getCompound(index);
        var merged=detail(previous);
        if(previous.contains("detail32")&&merged==null)return null;
        boolean changed=false;
        if(fine!=null){
            if(merged==null)merged=Detail.blank();
            var extra=Archive.delta(merged,fine);changed=extra.added()+extra.changed()>0;
            delta=new Archive.Delta(delta.added()+extra.added(),delta.changed()+extra.changed());
            for(int j=0;j<fine.length;j++)if(fine[j]!=-128)merged[j]=fine[j];
        }
        for(int i=0;i<pages.size();i++){
            var ref=pages.getCompound(i);byte[] bytes=ref.getByteArray("data");ref.remove("data");
            var prev=old.getCompound(i);
            if(i!=index&&prev.hasUUID("ref")){pages.set(i,prev.copy());continue;}
            if(!changed&&prev.hasUUID("ref")&&Arrays.equals(bytes,sheets.getByteArray(key(prev))))ref.putUUID("ref",prev.getUUID("ref"));
            else {
                ref.putUUID("ref",UUID.randomUUID());sheets.putByteArray(key(ref),bytes);
                if(i==index&&merged!=null)sheets.putByteArray("d:"+key(ref),Archive.pack(merged));
                setDirty();
            }
            if(i==index&&merged!=null)ref.putBoolean("detail32",true);
        }
        item.remove("gpSheet");item.remove("gpOnline");item.remove("gpGain");item.merge(full);return delta;
    }
    static final String RUNS="gpSurvey2";
    CompoundTag survey(CompoundTag item,int index,UUID ref){
        var pages=item.getList(RUNS,Tag.TAG_COMPOUND);
        if(index<0||index>=pages.size()||pages.size()>Archive.LIMIT)return null;
        var p=pages.getCompound(index);if(!p.hasUUID("ref")||!p.getUUID("ref").equals(ref))return null;
        var data=sheets.getCompound("s2:"+ref);
        return data.hasUUID("id")&&p.hasUUID("id")&&p.getUUID("id").equals(data.getUUID("id"))?data.copy():null;
    }
    Archive.Delta capture(CompoundTag item,RunSheet run,long base,long time){
        int n=run.count();if(n==0)return null;
        var pages=item.getList(RUNS,Tag.TAG_COMPOUND);if(pages.size()>Archive.LIMIT)return null;
        int index=pages.size(),old=0;
        for(int i=0;i<pages.size();i++){
            var p=pages.getCompound(i);if(!p.hasUUID("ref")||!p.hasUUID("id"))return null;
            if(!p.getUUID("id").equals(run.id))continue;
            var previous=survey(item,i,p.getUUID("ref"));if(previous==null)return null;
            var last=RunSheet.load(previous);if(last==null||last.count()>n)return null;
            if(Arrays.equals(last.values,run.values))return new Archive.Delta(0,0);
            index=i;old=last.count();break;
        }
        if(index>=Archive.LIMIT)return null;
        var data=run.save();data.putLong("base",base);data.putLong("time",time);
        var p=new CompoundTag();var ref=UUID.randomUUID();p.putUUID("id",run.id);p.putUUID("ref",ref);
        p.putLong("base",base);p.putLong("time",time);p.putInt("method",run.method);p.putInt("step",run.grid.step());
        if(index==pages.size())pages.add(p);else pages.set(index,p);
        sheets.put("s2:"+ref,data);item.put(RUNS,pages);setDirty();return new Archive.Delta(n-old,0);
    }
    static final int CORE_LIMIT=64;
    CompoundTag core(CompoundTag item,int index,UUID sample){
        return observation(item,index,sample)==null?null:sheets.getCompound("c:"+sample).copy();
    }
    tsu.geology.mod.api.CoreSample observation(CompoundTag item,int index,UUID sample){
        var refs=item.getList("gpCores",10);
        if(index<0||index>=refs.size()||refs.size()>CORE_LIMIT)return null;
        var entry=refs.getCompound(index);
        if(!entry.hasUUID("sample")||!sample.equals(entry.getUUID("sample")))return null;
        var saved=sheets.getCompound("c:"+sample);
        return CoreCodec.decode(saved).filter(c->c.sample().equals(sample)).orElse(null);
    }
    // 1 imported, 0 already held, -1 full or invalid. Never store unrelated custom item data.
    int recordCore(CompoundTag item,CompoundTag box){
        var sample=CoreCodec.decode(box).orElse(null);
        if(sample==null||item.contains("gpVersion")&&(!item.contains("gpVersion",3)||item.getInt("gpVersion")!=Archive.VERSION))return -1;
        var refs=item.getList("gpCores",10);
        if(item.contains("gpCores")&&item.get("gpCores")!=refs)return -1;
        var key="c:"+sample.sample();
        if(sheets.contains(key)&&!CoreCodec.decode(sheets.getCompound(key)).filter(sample::equals).isPresent())return -1;
        for(int i=0;i<refs.size();i++){
            var ref=refs.getCompound(i);if(!ref.hasUUID("sample"))return -1;
            if(ref.getUUID("sample").equals(sample.sample()))return sheets.contains(key)?0:-1;
        }
        if(refs.size()>=CORE_LIMIT)return -1;
        if(!sheets.contains(key)){
            var bore=Bore.load(box.getCompound("rbCore"));var clean=CoreCodec.encode(bore,sample.collar(),sample.time());
            clean.getCompound("rbCore").putUUID("sample",sample.sample());
            sheets.put(key,clean);setDirty();
        }
        var ref=new CompoundTag();ref.putUUID("sample",sample.sample());refs.add(ref);item.put("gpCores",refs);return 1;
    }
    boolean navigate(CompoundTag t,int encoded,UUID expected){
        if(encoded<0)return false;
        int offset=encoded-Archive.LIMIT*1024;
        boolean fine=offset>=0;
        int source=fine?offset/Detail.AREA:encoded>>>10,cell=fine?offset%Detail.AREA:encoded&1023;
        var data=at(t,source);if(data==null)return false;
        if(fine){
            var local=detail(t.getList("gpArchive",10).getCompound(source));
            if(local==null||!Detail.known(local,Archive.layer(t),cell))return false;
        }else if(!Archive.known(data,Archive.layer(t),cell))return false;
        if(t.contains("gpVersion")){
            var ref=t.getList("gpArchive",Tag.TAG_COMPOUND).getCompound(source);
            if(!ref.getUUID("ref").equals(expected))return false;
            t.putInt("gpPage",source);t.putLong("gpBase",ref.getLong("base"));t.putUUID("gpStation",ref.getUUID("id"));
        }else if(!t.getUUID("gpStation").equals(expected))return false;
        t.putInt("gpTarget",fine?1024+cell:cell);return true;
    }
}
