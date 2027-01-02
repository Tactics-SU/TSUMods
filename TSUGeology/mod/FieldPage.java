package tsu.geology.mod;

import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** Connection-local cache. Only references present on the held GP participate in the view. */
final class FieldPage {
    static final String[] NAMES={"MAG","EM","GR","Совместить"};
    private static final Map<UUID,StationNet.Sheet> cache=new LinkedHashMap<>(64,.75f,true);
    private static final Map<UUID,Long> pending=new HashMap<>();
    private static long retry;
    private static FieldAtlas atlas;
    private static String screen;
    static boolean overview=true,detail=true,wells=true;
    static void reset(){GridLayer.reset();CoreRecords.reset();cache.clear();pending.clear();retry=System.nanoTime();atlas=null;screen=null;}
    static void receive(StationNet.Sheet s){
        if(pending.remove(s.ref())==null||!Archive.valid(s.cells()))return;
        cache.put(s.ref(),s);if(cache.size()>Archive.LIMIT*2)cache.remove(cache.keySet().iterator().next());
        if(FieldTrace.enabled)FieldTrace.log("client receive ref={} {}",s.ref(),FieldTrace.stats(s.cells()));
    }
    static FieldAtlas read(CompoundTag t,String view,double scale){
        var grids=new ArrayList<FieldAtlas.Grid>();int mode=Archive.layer(t);
        var pages=t.getList("gpArchive",Tag.TAG_COMPOUND);
        long now=System.nanoTime();
        pending.entrySet().removeIf(e->now-e.getValue()>2_000_000_000L);
        if(!t.contains("gpVersion")){
            var old=Archive.read(t);
            if(!old.isEmpty()){
                var p=old.getFirst();byte[] cells=p.cells();
                if(atlas!=null&&atlas.grids.size()==1&&Arrays.equals(cells,atlas.grids.getFirst().cells()))cells=atlas.grids.getFirst().cells();
                grids.add(new FieldAtlas.Grid(0,p.id(),BlockPos.of(p.base()),cells));
            }
        }else if(t.contains("gpVersion",Tag.TAG_INT)&&t.getInt("gpVersion")==Archive.VERSION&&pages.size()<=Archive.LIMIT){
            for(int i=0;i<pages.size();i++){
                var n=pages.getCompound(i);if(!n.hasUUID("ref")||!n.hasUUID("id")||!n.contains("base",Tag.TAG_LONG))continue;
                var ref=n.getUUID("ref");var sheet=cache.get(ref);
                if(sheet!=null){
                    var base=BlockPos.of(n.getLong("base"));
                    grids.add(new FieldAtlas.Grid(i,ref,base,sheet.cells()));
                    if(sheet.fine()!=null)grids.add(new FieldAtlas.Grid(i,ref,base,sheet.fine()));
                }
                else if(now-retry>=0&&!pending.containsKey(ref)){
                    retry=now+120_000_000L;pending.put(ref,now);
                    if(FieldTrace.enabled)FieldTrace.log("client request view={} index={} ref={}",view,i,ref);
                    PacketDistributor.sendToServer(new StationNet.Action(8,i,ref));
                }
            }
        }
        grids.removeIf(grid->grid.fine()?!detail:!overview);
        if(mode==3&&grids.size()>1)FieldAtlas.align(grids,scale);
        if(atlas==null||atlas.mode!=mode||!atlas.grids.equals(grids)){
            atlas=new FieldAtlas(grids,mode);screen=null;
        }
        if(FieldTrace.enabled&&!view.equals(screen)){
            screen=view;FieldTrace.log("client draw view={} grids={} total={} samples={} layer={}",view,grids.size(),pages.size(),atlas.samples.size(),mode);
        }
        return atlas.frame(now);
    }
    static String values(byte[] data,int mode,int i){
        int v=data[mode*(data.length/3)+i];return NAMES[mode]+" "+(v==-128?"?":(v>0?"+":"")+v);
    }
    static void paint(GuiGraphics g,byte[] data,int mode,int i,int x,int y,int x1,int y1,int alpha){
        int v=data[mode*(data.length/3)+i];g.fill(x,y,x1,y1,alpha|(Archive.color(mode,v)&0xffffff));
    }
}
