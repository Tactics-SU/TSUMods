package tsu.geology.mod;

import java.util.Properties;
import java.util.zip.CRC32;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.slf4j.LoggerFactory;

/** Local, opt-in. Never log item NBT, world seed or player identity. */
final class FieldTrace {
    static volatile boolean enabled;
    static void configure(Properties props){
        enabled=Boolean.parseBoolean(props.getProperty("field","false").trim());
        if(enabled)log("enabled");
    }
    static void log(String message,Object... args){
        if(enabled)LoggerFactory.getLogger("tsugeology.field").info("GEO_FIELD "+message,args);
    }
    static String meta(CompoundTag t){
        var pages=t.getList("gpArchive",10);
        int i=Archive.selected(t,pages.size());var n=pages.getCompound(i);
        return "page="+(pages.isEmpty()?0:i+1)+"/"+pages.size()+" base="+BlockPos.of(t.getLong("gpBase")).toShortString()
            +" tick="+n.getLong("tick")+" ref="+(n.hasUUID("ref")?n.getUUID("ref"):"-")+" layer="+Archive.layer(t);
    }
    static String stats(byte[] cells){
        if(cells==null||cells.length!=3072)return "missing";
        var crc=new CRC32();crc.update(cells);
        var b=new StringBuilder("crc=").append(Long.toHexString(crc.getValue()));
        for(int m=0;m<3;m++){
            int known=0,signals=0;
            for(int i=m*1024;i<(m+1)*1024;i++)if(cells[i]!=Byte.MIN_VALUE){known++;if(cells[i]!=0)signals++;}
            b.append(switch(m){case 0->" MAG=";case 1->" EM=";default->" GR=";}).append(known).append('/').append(signals);
        }
        return b.toString();
    }
    static String delta(byte[] old,byte[] incoming){
        return Archive.delta(old,incoming).toString();
    }
}
