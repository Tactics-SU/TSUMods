package tsu.geology.mod;

import net.minecraft.nbt.*;
import java.util.*;
import java.util.zip.*;

/** Portable Overworld sheets. Keep the 0.11.1 lattice including its measured outer ring. */
final class Archive {
    // v1 is scoped to the owning save, Overworld, 128 m, MAG/EM/GR in that order.
    static final int VERSION=1, LIMIT=32;
    static boolean valid(byte[] raw){
        if(raw.length!=3072)return false;
        for(byte v:raw)if(v!=Byte.MIN_VALUE&&(v< -100||v>100))return false;
        return true;
    }
    record Page(UUID id,long base,long time,byte[] cells){}
    static final int[] COLORS={0xffa337,0x32d4ff,0xd18aff};
    static byte[] pack(byte[] raw){
        var z=new Deflater(1);try{
            z.setInput(raw);z.finish();byte[] dst=new byte[raw.length+128];int n=z.deflate(dst);
            if(!z.finished())throw new IllegalArgumentException("sheet size");return Arrays.copyOf(dst,n);
        }finally{z.end();}
    }
    static byte[] unpack(byte[] encoded){return unpack(encoded,false);}
    static byte[] unpack(byte[] encoded,boolean detail){
        var z=new Inflater();try{
            z.setInput(encoded);byte[] raw=new byte[detail?3*Detail.AREA:3072];
            if(encoded.length>raw.length+128||z.inflate(raw)!=raw.length||!z.finished()||z.getRemaining()!=0||!(detail?Detail.valid(raw):valid(raw)))throw new IllegalArgumentException("sheet length");return raw;
        }catch(DataFormatException e){throw new IllegalArgumentException("invalid field sheet",e);}finally{z.end();}
    }
    static List<Page> read(CompoundTag t){
        var pages=decode(t);return pages==null?List.of():pages;
    }
    private static List<Page> decode(CompoundTag t){
        var result=new ArrayList<Page>();
        if(!t.contains("gpVersion")){
            if(t.contains("gpArchive"))return null;
            if(!t.contains("gpSheet"))return result;
            byte[] old=t.getByteArray("gpSheet");
            if(!t.hasUUID("gpStation")||!t.contains("gpBase",Tag.TAG_LONG)||!valid(old))return null;
            result.add(new Page(t.getUUID("gpStation"),t.getLong("gpBase"),0,old.clone()));
        }else{
            if(!t.contains("gpVersion",Tag.TAG_INT)||t.getInt("gpVersion")!=VERSION||t.contains("gpSheet")||
               !(t.get("gpArchive") instanceof ListTag list)||list.getElementType()!=Tag.TAG_COMPOUND||list.size()>LIMIT)return null;
            for(var entry:list){
                var n=(CompoundTag)entry;
                if(!n.hasUUID("id")||!n.contains("base",Tag.TAG_LONG)||!n.contains("tick",Tag.TAG_LONG))return null;
                UUID id=n.getUUID("id");long base=n.getLong("base");
                if(result.stream().anyMatch(p->p.id.equals(id)&&p.base==base))return null;
                try{result.add(new Page(id,base,n.getLong("tick"),unpack(n.getByteArray("data"))));}
                catch(IllegalArgumentException ex){return null;}
            }
        }
        return result;
    }
    static int selected(CompoundTag t,int size){return size==0?0:Math.floorMod(t.getInt("gpPage"),size);}
    static int layer(CompoundTag t){return t.contains("gpLayer",Tag.TAG_INT)?Math.clamp(t.getInt("gpLayer"),0,3):3;}
    static boolean known(byte[] cells,int method,int i){
        if(i<0||i>=1024)return false;
        if(method!=3)return cells[method*1024+i]!=Byte.MIN_VALUE;
        return known(cells,0,i)||known(cells,1,i)||known(cells,2,i);
    }
    // A single measured plane always fills the cell, even when its value is zero.
    static int dominant(byte[] cells,int mode,int i){
        if(mode!=3)return mode;
        int best=-1,strength=-1;
        for(int m=0;m<3;m++){
            int v=cells[m*1024+i];
            if(v!=Byte.MIN_VALUE&&Math.abs(v)>strength){best=m;strength=Math.abs(v);}
        }
        return best;
    }
    static int color(int m,int v){
        if(v==-128)return 0xff23303c;
        int col=COLORS[m];double a=Math.sqrt(Math.abs(v)/100.0);int out=0xff000000;
        for(int shift=0;shift<24;shift+=8){int bg=0x1d424a>>shift&255;out|=((int)(bg+((col>>shift&255)-bg)*a))<<shift;}
        return out;
    }
    record Delta(int added,int changed){
        @Override public String toString(){return "added="+added+" changed="+changed;}
    }
    static Delta delta(byte[] old,byte[] incoming){
        int added=0,changed=0;
        for(int i=0;i<incoming.length;i++)if(incoming[i]!=Byte.MIN_VALUE){
            if(old[i]==Byte.MIN_VALUE)added++;else if(old[i]!=incoming[i])changed++;
        }
        return new Delta(added,changed);
    }
    static boolean merge(CompoundTag t,UUID id,long base,byte[] incoming,long now){return update(t,id,base,incoming,now)!=null;}
    // null: keep an unreadable/future/full archive intact, never evict a source.
    static Delta update(CompoundTag t,UUID id,long base,byte[] incoming,long now){
        if(!valid(incoming)){FieldTrace.log("server merge refused=invalid_input");return null;}
        var pages=decode(t);if(pages==null){FieldTrace.log("server merge refused=unreadable_archive");return null;}
        int i=0;
        while(i<pages.size()&&!(pages.get(i).id.equals(id)&&pages.get(i).base==base))i++;
        if(i>=LIMIT){FieldTrace.log("server merge refused=source_limit");return null;}
        byte[] merged=i<pages.size()?pages.get(i).cells:Scan.blank();
        var result=delta(merged,incoming);
        if(FieldTrace.enabled)FieldTrace.log("server merge source={} tick={} {} {}",id,now,i<pages.size()?"update":"new",result);
        for(int j=0;j<merged.length;j++)if(incoming[j]!=Byte.MIN_VALUE)merged[j]=incoming[j];
        var page=new Page(id,base,now,merged);
        if(i==pages.size())pages.add(page);else pages.set(i,page);
        var list=new ListTag();
        for(var p:pages){var n=new CompoundTag();n.putUUID("id",p.id);n.putLong("base",p.base);n.putLong("tick",p.time);n.putByteArray("data",pack(p.cells));list.add(n);}
        t.putInt("gpVersion",VERSION);t.put("gpArchive",list);t.putInt("gpPage",i);
        t.putLong("gpBase",base);t.putUUID("gpStation",id);t.putInt("gpTarget",-1);
        t.remove("gpSheet");t.remove("gpOnline");t.remove("gpGain");return result;
    }
}
