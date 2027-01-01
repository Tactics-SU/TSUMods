package tsu.geology.mod;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import static tsu.geology.mod.MapChecks.check;

/** Runs against the packaged mod, with no client or game launch. */
public final class TraceChecks {
    public static void main(String[] args)throws Exception{
        var props=new Properties();
        try(var in=TraceChecks.class.getResourceAsStream("/profiles/playable/debug.properties")){props.load(in);}
        check("false".equals(props.getProperty("field"))&&"false".equals(props.getProperty("quarry")));
        QuarryTrace.configure(props);check(!QuarryTrace.enabled);QuarryTrace.log("must_not_log");
        props.setProperty("quarry","true");QuarryTrace.configure(props);check(QuarryTrace.enabled&&!FieldTrace.enabled);
        props.remove("quarry");QuarryTrace.configure(props);check(!QuarryTrace.enabled);QuarryTrace.log("must_not_log");
        FieldTrace.configure(props);check(!FieldTrace.enabled);FieldTrace.log("must_not_log");
        props.setProperty("field","true");FieldTrace.configure(props);check(FieldTrace.enabled);
        var item=new CompoundTag();var store=new FieldStore(new CompoundTag());
        var id=UUID.randomUUID();long base=new BlockPos(-99,87,32).asLong();
        byte[] a=Scan.blank(),b=Scan.blank();
        Arrays.fill(a,0,65,(byte)0);Arrays.fill(b,1024,1098,(byte)1);
        check(store.copy(item,id,base,a,13287));
        check(store.copy(item,UUID.randomUUID(),new BlockPos(-93,87,32).asLong(),b,14462));
        Arrays.fill(a,65,112,(byte)-10);check(store.copy(item,id,base,a,14562));
        check(Arrays.equals(store.selected(item),a));
        FieldTrace.log("test {} {}",FieldTrace.meta(item),FieldTrace.stats(store.selected(item)));
        props.clear();FieldTrace.configure(props);FieldTrace.log("must_not_log");
    }
}
