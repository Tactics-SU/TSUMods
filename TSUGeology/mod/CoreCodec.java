package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import tsu.geology.mod.api.CoreSample;

final class CoreCodec {
    static CompoundTag encode(Bore b,BlockPos collar,long tick){
        var root=new CompoundTag();var t=b.log();root.put("rbCore",t);
        t.putUUID("sample",UUID.randomUUID());t.putLong("collar",collar.asLong());t.putLong("time",tick);
        t.putString("dimension","minecraft:overworld");t.putString("direction","down");return root;
    }
    static Optional<CoreSample> decode(CompoundTag root){
        var t=root.getCompound("rbCore");
        if(!t.hasUUID("sample")||!t.contains("collar",Tag.TAG_LONG)||!t.contains("time",Tag.TAG_LONG)
            ||!t.getString("dimension").equals("minecraft:overworld")||!t.getString("direction").equals("down"))return Optional.empty();
        var b=Bore.load(t);if(b==null||b.size()==0)return Optional.empty();
        var log=new ArrayList<CoreSample.Interval>();
        for(int start=0;start<b.size();){
            String s=b.samples.get(start);int end=start+1;
            while(end<b.size()&&b.samples.get(end).equals(s))end++;
            log.add(new CoreSample.Interval(start,end-1,s));start=end;
        }
        return Optional.of(new CoreSample(t.getUUID("sample"),b.id,BlockPos.of(t.getLong("collar")),t.getLong("time"),b.bottom,log));
    }
}
