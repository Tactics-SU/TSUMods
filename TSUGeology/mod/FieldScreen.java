package tsu.geology.mod;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

/** Standalone GP-1 screen; map filters never change the handheld measuring method. */
final class FieldScreen extends Screen {
    private static final int MINT=0xff77ffce,GOLD=0xffffbe49,WHITE=0xffe6f4ea;
    private int side,top;
    private double cx,cz,scale,startX,startY;
    private boolean pressed,dragged;
    private FieldAtlas atlas;
    private final java.util.List<java.util.UUID> route=new java.util.ArrayList<>();
    private java.util.List<tsu.geology.mod.api.CoreSample> selected(net.minecraft.nbt.CompoundTag t){
        var wells=CoreRecords.latest(t);
        route.removeIf(id->wells.stream().noneMatch(c->c.well().equals(id)));
        return route.stream().map(id->wells.stream().filter(c->c.well().equals(id)).findFirst().orElseThrow()).toList();
    }
    FieldScreen(){super(Component.literal("ГП-1"));}
    public boolean isPauseScreen(){return false;}
    protected void init(){side=width-149;top=(height-226)/2;if(scale==0)home();}
    private FieldLayer.Camera camera(){return new FieldLayer.Camera(cx,cz,scale,7,18,side-14,height-37);}
    private void home(){
        var p=minecraft.player;if(p==null)return;
        var tag=StationNet.tag(FieldSearch.held(p));var pages=tag.getList("gpArchive",10);
        double x0=p.getX(),x1=x0,z0=p.getZ(),z1=z0;
        for(int i=0;i<Math.clamp(pages.size(),1,Archive.LIMIT)&&tag.hasUUID("gpStation");i++){
            var pos=net.minecraft.core.BlockPos.of(pages.isEmpty()?tag.getLong("gpBase"):pages.getCompound(i).getLong("base"));
            x0=Math.min(x0,pos.getX()-2048);x1=Math.max(x1,pos.getX()+2048);
            z0=Math.min(z0,pos.getZ()-2048);z1=Math.max(z1,pos.getZ()+2048);
        }
        if(GpItem.charge(FieldSearch.held(p))>0)for(var c:CoreRecords.latest(tag)){
            var pos=c.collar();x0=Math.min(x0,pos.getX()-16);x1=Math.max(x1,pos.getX()+16);
            z0=Math.min(z0,pos.getZ()-16);z1=Math.max(z1,pos.getZ()+16);
        }
        cx=(x0+x1)/2;cz=(z0+z1)/2;
        scale=Math.min((side-14)/Math.max(4096,x1-x0),(height-37)/Math.max(4096,z1-z0));
    }
    public void tick(){
        var p=minecraft.player;
        if(p==null||p.level().dimension()!=Level.OVERWORLD||p.isDeadOrDying()||FieldSearch.held(p).isEmpty())onClose();
    }
    public boolean mouseScrolled(double x,double y,double dx,double dy){
        var c=camera();if(!c.contains(x,y)||dy==0)return false;
        scale=Math.clamp(scale*Math.pow(1.35,dy),.000001,2.0);
        cx+=c.worldX(x)-camera().worldX(x);cz+=c.worldZ(y)-camera().worldZ(y);return true;
    }
    private int button(int x,int y,boolean any){
        if(x<side||x>=side+140)return -1;
        if(y>=top+23&&y<top+37)return 12+(x-side)*3/140;
        int d=y-top-38;if(d<0)return -1;
        if(d>=162&&d<178)return 11;
        if(d>=144&&d<160)return 10;
        if(d<18)return 0;
        if(d<36)return 1+(x-side)*3/140;
        return d<(any?144:126)?d/18+2:-1;
    }
    public boolean mouseClicked(double x,double y,int key){
        var held=FieldSearch.held(minecraft.player);
        int runs=StationNet.tag(held).getList(FieldStore.RUNS,10).size();
        if(key==0&&x<side&&y<17&&runs>0&&runs<=Archive.LIMIT&&GpItem.charge(held)>0){minecraft.setScreen(new GridView(this,runs));return true;}
        if(key==1&&FieldPage.wells&&camera().contains(x,y)&&GpItem.charge(held)>0){
            var t=StationNet.tag(held);var well=WellMap.nearest(camera(),CoreRecords.latest(t),x,y);
            if(well==null)return false;
            if(hasShiftDown())minecraft.setScreen(new CoreJournal(this,CoreRecords.history(t).stream().filter(c->c.well().equals(well.well())).toList()));
            else if(!route.remove(well.well()))route.add(well.well());
            return true;
        }
        if(key!=0)return false;
        if(camera().contains(x,y)){pressed=true;dragged=false;startX=x;startY=y;return true;}
        int b=button((int)x,(int)y,GpItem.mode(FieldSearch.held(minecraft.player))==Signal.ANY);if(b<0)return false;
        if(b<4)PacketDistributor.sendToServer(new StationNet.Action(7,b==0?3:b-1));
        else switch(b){
            case 10->PacketDistributor.sendToServer(new StationNet.Action(10,0));
            case 11->{if(GpItem.charge(held)>0){var wells=selected(StationNet.tag(held));if(wells.size()>=2)minecraft.setScreen(new Transect(this,wells));}}
            case 12->FieldPage.overview=!FieldPage.overview;
            case 13->FieldPage.detail=!FieldPage.detail;
            case 14->FieldPage.wells=!FieldPage.wells;
            case 4->home();
            case 5->MapOverlay.fieldLayer=!MapOverlay.fieldLayer;
            case 6->{PacketDistributor.sendToServer(new StationNet.Action(5,-1));onClose();}
            case 7,8,9->PacketDistributor.sendToServer(new Signal.Control(new int[]{2,5,4}[b-7]));
        }
        return true;
    }
    public boolean mouseDragged(double x,double y,int key,double dx,double dy){
        if(!pressed||key!=0)return false;
        if(!dragged&&Math.hypot(x-startX,y-startY)<3)return true;
        cx-=(dragged?dx:x-startX)/scale;cz-=(dragged?dy:y-startY)/scale;dragged=true;return true;
    }
    public boolean mouseReleased(double x,double y,int key){
        if(!pressed||key!=0)return false;pressed=false;var c=camera();
        if(!dragged&&atlas!=null&&c.contains(x,y)){
            var action=atlas.course(c.worldX(Math.floor(x)),c.worldZ(Math.floor(y)));
            if(action!=null){PacketDistributor.sendToServer(action);onClose();}
        }
        return true;
    }
    public void render(GuiGraphics g,int mx,int my,float delta){
        g.fill(0,0,width,height,0xf5101a23);var p=minecraft.player;if(p==null)return;
        var held=FieldSearch.held(p);if(held.isEmpty())return;
        var t=StationNet.tag(held);var c=camera();var charge=GpItem.charge(held);
        atlas=charge>0?FieldPage.read(t,"GP",scale):null;
        g.fill(7,18,side-7,height-19,0xff0a131c);
        g.drawString(font,t.contains(FieldStore.RUNS)?"← Карты DEEP":"С ↑  ·  Архив 128 / 32 м",7,5,WHITE);
        String info="";
        if(atlas!=null){
            info=FieldLayer.render(g,atlas,c,t,mx,my,false);
            int x=c.px(p.getX()),y=c.py(p.getZ());if(c.contains(x,y))g.fill(x-2,y-2,x+3,y+3,MINT);
            int n=0;if(FieldPage.wells)for(var well:selected(t)){
                n++;var at=well.collar();int u=c.px(at.getX()),v=c.py(at.getZ());
                if(c.contains(u,v))g.drawCenteredString(font,""+n,u,v-14,GOLD);
            }
        }
        if(info.isEmpty())info=t.contains("gpCores")?"ПКМ: в разрез · Shift+ПКМ: история":"ЛКМ: курс · тяни карту · колесо: масштаб";
        g.drawString(font,font.plainSubstrByWidth(info,side-10),7,height-14,WHITE);
        int mode=Archive.layer(t),count=t.getList("gpArchive",10).size();if(count==0&&t.contains("gpSheet"))count=1;
        int search=Signal.mode(t);boolean any=search==Signal.ANY;int hover=button(mx,my,any);
        String modeName=any?"Любая аномалия":FieldPage.NAMES[search];
        g.drawString(font,modeName+" · "+charge/1000+"%",side,top,GOLD);
        g.drawString(font,charge==0?"Нет заряда":count==0?"Копируй данные на ГС-1":"Источники: "+count,side,top+13,WHITE);
        for(int i=0;i<3;i++){
            int x=side+i*140/3;boolean on=i==0?FieldPage.overview:i==1?FieldPage.detail:FieldPage.wells;
            g.fill(x,top+23,x+45,top+36,hover==12+i?0xff456579:on?0xff265d61:0xff25313f);
            g.drawCenteredString(font,i==0?"128 м":i==1?"32 м":"Устья",x+22,top+26,on?MINT:0xff8795a0);
        }
        String[] labels={"Совместить","MAG","EM","GR","Вся карта","Xaero: "+(MapOverlay.fieldLayer?"вкл":"выкл"),"Локальный поиск","Звук: "+(GpItem.muted(held)?"выкл":"вкл"),"В инвентаре: "+(GpItem.inventory(held)?"вкл":"выкл"),"Порог: "+GpItem.threshold(held)};
        for(int i=0;i<labels.length-(any?0:1);i++){
            boolean method=i>=1&&i<=3;int x=side+(method?(i-1)*140/3:0),y=top+38+(method?1:i==0?0:i-2)*18;
            int w=method?45:140;boolean active=i==(mode==3?0:mode+1);
            g.fill(x,y,x+w,y+16,active?0xff265d61:hover==i?0xff456579:0xff2a4153);
            if(active)g.renderOutline(x,y,w,16,MINT);
            g.drawCenteredString(font,labels[i],x+w/2,y+4,method?0xff000000|Archive.COLORS[i-1]:WHITE);
        }
        g.fill(side,top+182,side+140,top+198,hover==10?0xff456579:0xff2a4153);
        int total=t.getList("gpCores",10).size();int loaded=charge==0?0:CoreRecords.history(t).size();
        g.drawCenteredString(font,"Записать керны "+loaded+"/"+total,side+70,top+186,WHITE);
        if(hover==10||hover==11){
            String tip=hover==10?"Из ящиков в инвентаре · до 64 проб":"ПКМ: выбери скважины по порядку";
            int w=font.width(tip);g.fill(width-w-13,1,width-3,15,0xff142536);g.drawString(font,tip,width-w-8,4,MINT);
        }
        g.fill(side,top+200,side+140,top+216,hover==11?0xff456579:0xff2a4153);
        g.drawCenteredString(font,"Разрез · "+route.size()+" точек",side+70,top+204,route.size()<2?0xff8c9daa:MINT);
        g.drawString(font,"X "+(int)p.getX()+"   Z "+(int)p.getZ(),side,top+218,WHITE);
    }
}
