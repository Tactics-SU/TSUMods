package tsu.geology.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/** Shared projection in GUI pixels. No terrain, live stations or engineering data. */
final class FieldLayer {
    record Camera(double x,double z,double scale,int left,int top,int width,int height){
        int px(double world){return left+width/2+(int)Math.round((world-x)*scale);}
        int py(double world){return top+height/2+(int)Math.round((world-z)*scale);}
        double worldX(double u){return x+(u-left-width/2+.5)/scale;}
        double worldZ(double v){return z+(v-top-height/2+.5)/scale;}
        boolean contains(double u,double v){return u>=left&&v>=top&&u<left+width&&v<top+height;}
    }
    static String render(GuiGraphics g,FieldAtlas atlas,Camera c,CompoundTag t,int mx,int my,boolean xaero,java.util.function.Consumer<StationNet.Action> select){
        int right=c.left+c.width,bottom=c.top+c.height;
        g.enableScissor(c.left,c.top,right,bottom);
        try{
            if(GridLayer.layer(t)!=4)for(var s:atlas.samples){
                int h=s.half(),x=c.px(s.drawX()-h),y=c.py(s.drawZ()-h),xx=c.px(s.drawX()+h),yy=c.py(s.drawZ()+h);
                if(x>=right||y>=bottom||xx<=c.left||yy<=c.top||xx<=x||yy<=y)continue;
                FieldPage.paint(g,s.grid().cells(),s.method(),s.cell(),x,y,xx,yy,xaero?0x99000000:0xff000000);
                if(!xaero&&xx-x>=32&&yy-y>=16&&s.equals(atlas.pick(s.drawX(),s.drawZ(),atlas.mode)))
                    g.drawCenteredString(Minecraft.getInstance().font,Integer.toString(s.value()),(x+xx)/2,(y+yy)/2-4,0xffffffff);
                if(s.grid().fine()&&xx-x>=4)g.renderOutline(x,y,xx-x,yy-y,0x806af3cc);
            }
            for(var grid:atlas.grids){
                if(grid.fine())continue;
                int u=c.px(grid.origin().getX()),v=c.py(grid.origin().getZ());
                if(c.contains(u,v))g.renderOutline(u-3,v-3,7,7,0xffffffff);
            }
            var gridHit=GridLayer.draw(g,c,t,mx,my,xaero);
            if(gridHit!=null&&gridHit.action()!=null)select.accept(gridHit.action());
            int target=t.contains("gpTarget")?t.getInt("gpTarget"):-1;
            if(target>=0&&target<1024+Detail.AREA){
                var base=BlockPos.of(t.getLong("gpBase"));int h=target>=1024?16:64;
                if(target<1024)for(var grid:atlas.grids)if(!grid.fine()&&grid.origin().equals(base)){base=grid.display();break;}
                int x=base.getX()+Detail.targetX(target),z=base.getZ()+Detail.targetZ(target);
                int w=Math.max(5,c.px(x+h)-c.px(x-h));g.renderOutline(c.px(x)-w/2,c.py(z)-w/2,w,w,0xffffbf49);
            }
            var wells=FieldPage.wells?WellMap.draw(g,c,CoreRecords.latest(t),mx,my):"";
            if(!c.contains(mx,my))return "";
            if(!wells.isEmpty())return wells;
            if(gridHit!=null)return gridHit.text();
            if(GridLayer.layer(t)==4)return "";
            double x=c.worldX(mx),z=c.worldZ(my);var hit=atlas.pick(x,z,atlas.mode);if(hit==null)return "";
            int h=hit.half(),l=c.px(hit.drawX()-h),a=c.py(hit.drawZ()-h);
            g.renderOutline(l,a,Math.max(1,c.px(hit.drawX()+h)-l),Math.max(1,c.py(hit.drawZ()+h)-a),0xff77ffce);
            var text=new StringBuilder();
            for(int m=0;m<3;m++)if(atlas.mode==3||atlas.mode==m){
                var reading=atlas.pick(x,z,m);
                if(reading!=null){
                    boolean visible=atlas.mode==3&&hit.method()==m;
                    if(visible)text.append('[');
                    text.append(FieldPage.values(reading.grid().cells(),m,reading.cell()));
                    if(reading.half()!=h)text.append("/"+reading.half()*2+"м");
                    if(visible)text.append(']');
                    text.append("  ");
                }
            }
            return text+"· "+h*2+" м → "+hit.x()+" / "+hit.z();
        }finally{g.disableScissor();}
    }
    static void draw(GuiGraphics g,Minecraft mc,double cx,double cz,double scale,int w,int h,int mx,int my){
        for(var hand:mc.player.getHandSlots()){
            var sample=tsu.geology.mod.api.CoreSample.read(hand);
            if(sample.isEmpty())continue;
            var pos=sample.get().collar();var cam=new Camera(cx,cz,scale,0,0,w,h);
            int u=cam.px(pos.getX()),v=cam.py(pos.getZ());
            if(cam.contains(u,v)){g.renderOutline(u-5,v-5,11,11,0xffffbf49);g.drawCenteredString(mc.font,"Керн",u,v-16,0xffffbf49);}
            g.drawString(mc.font,"Керн: "+pos.toShortString(),9,12,0xffffbf49);return;
        }
        var held=FieldSearch.held(mc.player);if(held.isEmpty()||GpItem.charge(held)==0)return;
        var t=StationNet.tag(held);if(!t.hasUUID("gpStation")&&!t.contains("gpCores")&&!t.contains(FieldStore.RUNS))return;
        var atlas=FieldPage.read(t,"Xaero",scale);
        var info=render(g,atlas,new Camera(cx,cz,scale,0,0,w,h),t,mx,my,true,a->{});
        String label="ГП-1 · "+GridLayer.LABELS[GridLayer.layer(t)]+" · "+DisplayScale.read(t).label()+"  "+info;
        int x=w-mc.font.width(label)-10;g.fill(x-4,9,w-6,24,0xcc102030);g.drawString(mc.font,label,x,12,0xff77ffce);
    }
}
