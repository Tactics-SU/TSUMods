package tsu.geology.mod;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

/** GP-1: two selectable immutable snapshots. No client-side access to geology. */
final class GridView extends Screen {
    private static final int TEXT=0xffdbe9eb,GOLD=0xffffbd48,MINT=0xff78f3cd;
    private static final int[][] RAMP={{0x2b2d36,0x2358a4,0x12b8cf,0xd2ffff},{0x2b2d36,0xa63e29,0xf2841b,0xfff685}};
    private static final int[] CHANNEL={16,8,0};
    private static int palette;
    static int color(int value){
        double t=Math.min(1,Math.abs(value)/100.);
        if(palette==1){int k=(int)Math.round(t*210);return value<0?0xff1c303e+(k*9/10<<8)+k*4/5:0xff1c303e+(k<<16)+(k/2<<8);}
        var ramp=RAMP[value<0?0:1];int i=Math.min(2,(int)(3*t)),rgb=0xff000000;
        for(int shift:CHANNEL){int a=ramp[i]>>shift&255,b=ramp[i+1]>>shift&255;rgb|=(int)Math.round(a+(b-a)*(3*t-i))<<shift;}
        return rgb;
    }
    private record Page(RunSheet sheet,BlockPos base){}
    private final Map<UUID,Page> pages=new LinkedHashMap<>();
    private final FieldScreen parent;
    private int a,b,size,side,top,hover=-1,delay;
    private boolean depth,lines=true,showB,dragged;
    private double cx,cz,scale,startX,startY;
    private UUID centered;
    private DisplayScale display=DisplayScale.DEFAULT;
    GridView(FieldScreen parent,int count){super(Component.literal("ГП-1 · DEEP"));this.parent=parent;a=count-1;b=Math.max(0,a-1);}
    public boolean isPauseScreen(){return false;}
    protected void init(){side=width-138;size=Math.min(side-12,height-40);top=(height-220)/2;centered=null;}
    static void receive(CompoundTag t){
        var screen=Minecraft.getInstance().screen;
        if(t.contains("menu")){if(screen instanceof StationScreen s)s.grid(t);return;}
        GridLayer.accept(t);
        if(screen instanceof GridView v&&t.hasUUID("ref")&&v.pages.size()<Archive.LIMIT){
            var sheet=RunSheet.load(t);if(sheet!=null)v.pages.put(t.getUUID("ref"),new Page(sheet,BlockPos.of(t.getLong("base"))));
        }
    }
    private ListTag refs(){return StationNet.tag(FieldSearch.held(minecraft.player)).getList(FieldStore.RUNS,10);}
    private UUID ref(int i){var t=refs().getCompound(i);return t.hasUUID("ref")?t.getUUID("ref"):null;}
    private int active(){return showB?b:a;}
    private Page page(){return pages.get(ref(active()));}
    public void tick(){
        var p=minecraft.player;
        if(p==null||p.isDeadOrDying()||p.level().dimension()!=Level.OVERWORLD||GpItem.charge(FieldSearch.held(p))<=0){onClose();return;}
        int n=refs().size();if(n==0||n>Archive.LIMIT){onClose();return;}
        a=Math.min(a,n-1);b=Math.min(b,n-1);
        if(--delay<=0){for(int i:new int[]{active(),showB?a:b}){var id=ref(i);if(id!=null&&!pages.containsKey(id)){
            PacketDistributor.sendToServer(new StationNet.Action(12,i,id));delay=10;break;}}}
    }
    private void center(Page p){cx=p.base.getX();cz=p.base.getZ();scale=size/(double)(2*p.sheet.grid.radius()+p.sheet.grid.step());centered=p.sheet.id;}
    private int px(double x){return side/2+(int)Math.round((x-cx)*scale);}
    private int py(double z){return height/2+(int)Math.round((z-cz)*scale);}
    private String title(int i){var r=refs().getCompound(i);int m=r.getInt("method");return (i+1)+"  "+(m>=0&&m<4?Response.Method.values()[m]:"?")+" · "+r.getInt("step")+" м";}
    private int button(int x,int y){return x>=side&&x<side+132&&y>=top&&y<top+180?(y-top)/18:-1;}
    public boolean mouseClicked(double x,double y,int key){
        int op=button((int)x,(int)y),d=key==1?-1:1,n=refs().size();if(n==0)return false;
        switch(op){
            case 0->{a=Math.floorMod(a+d,n);showB=false;centered=null;}
            case 1->{b=Math.floorMod(b+d,n);showB=true;centered=null;}
            case 2->showB=!showB;
            case 3->palette=1-palette;
            case 4->lines=!lines;
            case 5->depth=!depth;
            case 6->centered=null;
            case 7->{PacketDistributor.sendToServer(new StationNet.Action(5,-1));onClose();}
            case 8->minecraft.setScreen(parent);
            case 9->onClose();
            default->{startX=x;startY=y;dragged=false;return x<side;}
        }
        delay=0;dragged=true;return true;
    }
    public boolean mouseDragged(double x,double y,int k,double dx,double dy){
        if(k!=0||x>=side||scale<=0)return false;
        if(dragged||Math.hypot(x-startX,y-startY)>=3){dragged=true;cx-=dx/scale;cz-=dy/scale;}return true;
    }
    public boolean mouseReleased(double x,double y,int k){
        if(k==0&&!dragged&&x<side&&hover>=0&&page()!=null&&page().sheet.values[hover]>=-100){
            PacketDistributor.sendToServer(new StationNet.Action(13,(active()<<13)|hover,ref(active())));onClose();return true;
        }return false;
    }
    public boolean mouseScrolled(double x,double y,double dx,double dy){
        if(x>=side||scale<=0)return false;double old=scale;scale=Math.clamp(scale*Math.pow(1.3,dy),.01,6.);
        cx+=(x-side/2)*(1/old-1/scale);cz+=(y-height/2)*(1/old-1/scale);return true;
    }
    private int value(RunSheet s,int i,boolean meters){
        if(s.values[i]<-100||!meters)return display.value(s,i);return s.depth[i]<0?-128:Math.min(100,s.depth[i]/2);
    }
    private boolean contour(RunSheet s,int i,int v,boolean meters){
        int w=value(s,i,meters);return w>=-100&&Math.abs(v)/20!=Math.abs(w)/20;
    }
    private void drawMap(GuiGraphics g,Page p,int mx,int my,boolean meters){
        var s=p.sheet;int n=s.grid.side();double half=s.grid.step()*.5;
        g.enableScissor(4,17,side-4,height-16);
        for(int i=0;i<s.values.length;i++){
            int x=p.base.getX()+s.dx(i),z=p.base.getZ()+s.dz(i),u=px(x-half),v=py(z-half),r=px(x+half),t=py(z+half);
            if(u>=side-4||r<=4||t<=17||v>=height-16||r<=u||t<=v)continue;
            int a=value(s,i,meters);if(a==RunSheet.UNKNOWN)continue;
            if(a==RunSheet.MASK){g.renderOutline(u,v,r-u,t-v,0xff434957);continue;}
            g.fill(u,v,r,t,color(a));
            if(lines&&i%n>0&&contour(s,i-1,a,meters))g.fill(u,v,u+1,t,0xaaefefff);
            if(lines&&i>=n&&contour(s,i-n,a,meters))g.fill(u,v,r,v+1,0xaaefefff);
            if(r-u>=32)g.drawCenteredString(font,""+(meters?s.depth[i]:a),px(x),py(z)-4,TEXT);
            if(mx>=u&&mx<r&&my>=v&&my<t&&mx>=4&&mx<side-4&&my>=17&&my<height-16){hover=i;g.renderOutline(u,v,r-u,t-v,GOLD);}
        }
        int x=px(p.base.getX()),y=py(p.base.getZ());g.renderOutline(x-3,y-3,7,7,GOLD);
        var player=minecraft.player;x=px(player.getX());y=py(player.getZ());g.fill(x-2,y-2,x+3,y+3,MINT);
        var item=StationNet.tag(FieldSearch.held(player));
        for(var well:CoreRecords.latest(item)){var c=well.collar();g.drawCenteredString(font,"+",px(c.getX()),py(c.getZ())-4,TEXT);}
        g.disableScissor();
        String tip=hover<0?"ЛКМ: курс · тяни · колесо":(p.base.getX()+s.dx(hover))+" / "+(p.base.getZ()+s.dz(hover))+"  "+(meters?s.depth[hover]+" м":""+display.value(s,hover));
        g.drawString(font,tip,6,height-13,GOLD);
    }
    public void render(GuiGraphics g,int mx,int my,float dt){
        display=DisplayScale.read(StationNet.tag(FieldSearch.held(minecraft.player)));
        g.fill(0,0,width,height,0xff101a24);hover=-1;var p=page();boolean meters=p!=null&&depth&&p.sheet.method==3;
        if(p!=null){if(centered==null)center(p);drawMap(g,p,mx,my,meters);}
        g.drawString(font,(showB?"B · ":"A · ")+title(active())+(p==null?" …":"  R"+p.sheet.grid.radius()+" · "+(p.sheet.local?"лок.":p.sheet.raw.length==0?"архив":display.label())),6,4,TEXT);
        String[] labels={"A: "+title(a),"B: "+title(b),"A ↔ B · та же точка","Палитра: "+(palette==0?"C":"B"),"Изолинии: "+(lines?"да":"нет"),meters?"SEIS: глубина":"SEIS: отклик","К станции","Снять курс","← Основной экран","Закрыть"};
        for(int i=0;i<labels.length;i++){int y=top+18*i;g.fill(side,y,side+132,y+16,button(mx,my)==i?0xff456579:0xff2a4153);g.drawCenteredString(font,labels[i],side+66,y+4,i==(showB?1:0)?MINT:TEXT);}
        for(int i=0;i<=120;i++)g.fill(side+5+i,top+184,side+6+i,top+193,color((meters?100:200)*i/120-(meters?0:100)));
        g.drawString(font,meters?"0      100     ≥200 м":"−100     0     +100",side+5,top+195,TEXT);
        g.drawString(font,"ЛКМ/ПКМ: лист ±1",side+4,top+208,MINT);
    }
}
