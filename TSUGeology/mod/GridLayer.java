package tsu.geology.mod;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.network.PacketDistributor;

/** The same projection and sample selection on GP-1 and Xaero. */
final class GridLayer {
    static final String[] LABELS={"MAG · магнитный отклик","EM · проводимость","GR · плотность","Все · смена каналов","SEIS · отражение"};
    private record Page(UUID id,BlockPos origin,RunSheet sheet,long time){}
    private record Entry(Page p,int index){}
    private static final Map<UUID,Page> cache=new LinkedHashMap<>(64,.75f,true);
    private static final Map<UUID,Long> pending=new HashMap<>();
    private static long next;
    static void reset(){cache.clear();pending.clear();next=0;}
    static int layer(CompoundTag t){return t.contains("gpGridLayer",3)?Math.clamp(t.getInt("gpGridLayer"),0,4):Archive.layer(t);}
    static void accept(CompoundTag t){
        if(!t.hasUUID("ref"))return;var id=t.getUUID("ref");if(pending.remove(id)==null)return;
        var sheet=RunSheet.load(t);if(sheet==null)return;
        cache.put(id,new Page(id,BlockPos.of(t.getLong("base")),sheet,t.getLong("time")));
        if(cache.size()>64)cache.remove(cache.keySet().iterator().next());
    }
    private static List<Entry> read(CompoundTag t,int mode){
        var refs=t.getList(FieldStore.RUNS,10);var entries=new ArrayList<Entry>();if(refs.size()>Archive.LIMIT)return entries;
        long now=System.nanoTime();pending.entrySet().removeIf(e->now-e.getValue()>2_000_000_000L);
        int mask=0;
        for(int i=0;i<refs.size();i++){
            var ref=refs.getCompound(i);if(!ref.hasUUID("ref"))continue;
            var id=ref.getUUID("ref");var page=cache.get(id);
            if(page==null){
                if(now>=next&&!pending.containsKey(id)){
                    pending.put(id,now);next=now+150_000_000L;PacketDistributor.sendToServer(new StationNet.Action(12,i,id));
                }
                continue;
            }
            var s=page.sheet;if(s.local?!FieldPage.detail:!FieldPage.overview)continue;
            if(mode!=3&&s.method!=(mode==4?3:mode))continue;
            mask|=1<<s.method;entries.add(new Entry(page,i));
        }
        if(mode==3&&mask!=0){
            int skip=(int)Math.floorMod(now/2_000_000_000L,Integer.bitCount(mask));
            while(skip-->0)mask&=mask-1;
            int show=Integer.numberOfTrailingZeros(mask);entries.removeIf(e->e.p.sheet.method!=show);
        }
        entries.sort(Comparator.comparingInt((Entry e)->-e.p.sheet.grid.step()).thenComparingLong(e->e.p.time));
        return entries;
    }
    record Hit(StationNet.Action action,String text){}
    static Hit draw(GuiGraphics g,FieldLayer.Camera c,CompoundTag t,int mx,int my,boolean xaero){
        int mode=layer(t);var pages=read(t,mode);var display=DisplayScale.read(t);Hit hit=null;
        int right=c.left()+c.width(),bottom=c.top()+c.height();
        for(var e:pages){var p=e.p;var s=p.sheet;int h=s.grid.step()/2;
            if(c.px(p.origin.getX()+s.grid.radius()+h)<c.left()||c.px(p.origin.getX()-s.grid.radius()-h)>right||
               c.py(p.origin.getZ()+s.grid.radius()+h)<c.top()||c.py(p.origin.getZ()-s.grid.radius()-h)>bottom)continue;
            for(int i=0;i<s.values.length;i++){
                if(s.values[i]<-100)continue;
                int x=p.origin.getX()+s.dx(i),z=p.origin.getZ()+s.dz(i);
                int l=c.px(x-h),u=c.py(z-h),r=c.px(x+s.grid.step()-h),b=c.py(z+s.grid.step()-h);
                if(r<=l||b<=u||l>=right||u>=bottom||r<=c.left()||b<=c.top())continue;
                int value=display.value(s,i);
                g.fill(l,u,r,b,(GridView.color(value)&0xffffff)|(xaero?0x88000000:0xff000000));
                if(!xaero&&r-l>=32)g.drawCenteredString(Minecraft.getInstance().font,""+value,(l+r)/2,(u+b)/2-4,0xffffffff);
                if(c.contains(mx,my)&&mx>=l&&mx<r&&my>=u&&my<b){
                    String text=Response.Method.values()[s.method]+" "+value+(s.method==3&&s.depth[i]>=0?" · ~"+s.depth[i]+" м":"")+
                        " · "+s.grid.step()+" м · "+x+" / "+z+(s.local?" · лок.":s.raw.length==0?" · архив":"");
                    hit=new Hit(new StationNet.Action(13,(e.index<<13)|i,p.id),text);
                }
            }
        }
        for(var e:pages){var p=e.p.origin;g.renderOutline(c.px(p.getX())-3,c.py(p.getZ())-3,7,7,0xffffbd48);}
        if(t.contains("gpWaypoint2",4)){var p=BlockPos.of(t.getLong("gpWaypoint2"));g.renderOutline(c.px(p.getX())-6,c.py(p.getZ())-6,13,13,0xff78f3cd);}
        if(hit==null&&mode==3&&!pages.isEmpty())return new Hit(null,Response.Method.values()[pages.getFirst().p.sheet.method].name());
        return hit;
    }
}
