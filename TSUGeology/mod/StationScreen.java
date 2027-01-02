package tsu.geology.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid="tsugeology",value=Dist.CLIENT)
public final class StationScreen extends AbstractContainerScreen<StationMenu> {
    private static final String[] AREAS={"Круг","СВ","ЮВ","ЮЗ","СЗ","Север","Восток","Юг","Запад"};
    private static final String[] FAULT={"","Нет модели","Нет вибратора","Нет опоры","Нужны 8 рам","Нет мачты","Нет датчика"};
    private static final int GOLD=0xffffbe49,WHITE=0xffe6f4ea,MINT=0xff77ffce;
    private StationNet.View v;
    private RunSheet sheet;
    private int energy,fault,rate;
    private BlockPos origin;
    void grid(net.minecraft.nbt.CompoundTag t){
        if(t.getInt("menu")!=menu.containerId)return;
        sheet=RunSheet.load(t);energy=t.getInt("energy");fault=t.getInt("fault");rate=t.getInt("rate");origin=BlockPos.of(t.getLong("base"));
    }
    private final byte[] data=Scan.blank();
    @SubscribeEvent public static void register(RegisterMenuScreensEvent e){e.register(StationMenu.TYPE.get(),StationScreen::new);}
    private StationScreen(StationMenu m,Inventory inv,Component name){super(m,inv,name);imageWidth=298;imageHeight=228;}
    static void accept(StationNet.View view){
        if(Minecraft.getInstance().screen instanceof StationScreen s&&s.menu.containerId==view.menu()){
            if(FieldTrace.enabled&&(s.v==null||s.v.fault()!=view.fault()||s.v.run()!=view.run()||(s.v.dock()<0)!=(view.dock()<0)))
                FieldTrace.log("client menu={} pos={} run={} fast={} fault={} charge={}",view.menu(),BlockPos.of(view.pos()),view.run(),view.fast(),view.fault(),view.dock());
            s.v=view;System.arraycopy(view.sheet(),0,s.data,view.method()*1024,1024);
        }
    }
    private int button(int x,int y){
        if(x<150||x>=289)return -1;
        if(sheet!=null){
            if(y>=39&&y<54)return x<216?5:6;
            if(y>=56&&y<72&&x>=218)return 4;
        }
        if(y>=56&&y<72)return 1;
        if(y>=74&&y<90)return 2;
        if(y>=114&&y<130)return 3;
        return -1;
    }
    public boolean mouseClicked(double x,double y,int key){
        int u=(int)x-leftPos-8,w=(int)y-topPos-7;
        if(key==0&&v!=null&&!v.run()&&v.focus()<0&&menu.getCarried().isEmpty()&&u>=0&&u<128&&w>=0&&w<128){
            int cell=w/4*32+u/4;
            if(Detail.allowed(cell)&&v.sheet()[cell]!=-128)net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                new StationNet.Action(9,menu.containerId*1024+cell));
            return true;
        }
        int id=button((int)x-leftPos,(int)y-topPos);
        if(key==0&&id>0&&menu.getCarried().isEmpty()){
            if(FieldTrace.enabled)FieldTrace.log("client menu={} click={}",menu.containerId,id);
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,id);return true;
        }
        return super.mouseClicked(x,y,key);
    }
    private int shownReport;
    protected void containerTick(){
        super.containerTick();var r=menu.report;
        if(FieldTrace.enabled&&shownReport!=r.get(3)){
            shownReport=r.get(3);FieldTrace.log("client copy menu={} status={} added={} changed={}",menu.containerId,r.get(0),r.get(1),r.get(2));
        }
    }
    protected void renderBg(GuiGraphics g,float partial,int x,int y){
        g.fill(leftPos,topPos,leftPos+imageWidth,topPos+imageHeight,0xff162635);
        g.fill(leftPos,topPos,leftPos+imageWidth,topPos+2,MINT);
        for(var slot:menu.slots){
            int u=leftPos+slot.x,w=topPos+slot.y;
            g.fill(u-1,w-1,u+17,w+17,slot.index==0?GOLD:0xff415569);g.fill(u,w,u+16,w+16,0xff0a151d);
        }
    }
    private void label(GuiGraphics g,String text,int y,int color){g.drawString(font,text,150,y,color,false);}
    private void survey(GuiGraphics g,int x,int y){
        var a=sheet;int n=a.grid.side(),seconds=(a.ticks()+19)/20;String tip="Белый квадрат — пост";
        for(int i=0;i<a.values.length;i++){
            int u=8+128*(i%n)/n,v=6+128*(i/n)/n,r=8+128*(i%n+1)/n,b=6+128*(i/n+1)/n;
            int value=a.values[i];
            if(value>=-100)g.fill(u,v,r,b,GridView.color(value));
            else if(value==RunSheet.MASK)g.renderOutline(u,v,r-u,b-v,0xff546273);
            else if(a.includes(i))g.fill(u,v,r,b,0xff0a131c);
            if(i==a.values.length/2)g.renderOutline(u,v,r-u,b-v,WHITE);
            if(x>=u&&x<r&&y>=v&&y<b)tip=value==RunSheet.MASK?"Старая геология":value< -100?"Нет замера":(origin.getX()+a.dx(i))+" / "+(origin.getZ()+a.dz(i))+" · "+value+(a.method==3&&a.depth[i]>=0?" · "+a.depth[i]+" м":"");
        }
        label(g,Response.Method.values()[a.method]+" · R"+a.radius()+" / "+a.grid.step()+" м"+(a.fast?" ×10":""),6,GOLD);
        label(g,energy+" FE · "+(a.fast?0:rate)+" FE/t",17,WHITE);
        String status=fault!=0?"Стоп "+fault:a.ticks()==0?"Готово":!a.run?"Пауза":!a.fast&&energy<rate?"Нет FE":"Идёт";
        label(g,status+" "+a.cursor+"/"+a.order.length+" · "+seconds+"с",28,MINT);
        String[] labels={RunSheet.ANGLES[a.sector]+"°","N +"+a.azimuth*45+"°",a.run?"Пауза":"Сканировать","Копировать в ГП-1",a.local?"Локально":"Обзор",a.percent+"% · "+a.radius()+"м"};
        int[] ids={1,4,2,3,5,6},ys={56,56,74,114,39,39};
        for(int i=0;i<labels.length;i++){int left=i==1?218:i==5?216:150,right=i==0?217:i==4?215:289;
            g.fill(left,ys[i],right,ys[i]+15,button(x,y)==ids[i]?0xff456579:0xff2a4153);
            g.drawCenteredString(font,labels[i],(left+right)/2,ys[i]+4,a.run&&ids[i]!=2&&ids[i]!=3?0xff8795a0:WHITE);}
        var item=menu.getSlot(0).getItem();g.drawString(font,item.isEmpty()?"ГП-1 · зарядка":GpItem.charge(item)+" FE",174,99,MINT,false);
        var report=menu.report;label(g,switch(report.get(0)){case 1->"Записано: +"+report.get(1);case 2->"Вставь ГП-1";case 3->"Нет данных / места";default->"";},132,GOLD);
        g.drawString(font,font.plainSubstrByWidth(tip,139),8,135,GOLD);
    }
    protected void renderLabels(GuiGraphics g,int mx,int my){
        if(sheet!=null){survey(g,mx-leftPos,my-topPos);return;}
        if(v==null)return;
        int x=mx-leftPos,y=my-topPos,mode=v.method(),secs=(v.ticks()+19)/20;
        boolean detail=v.focus()>=0;
        int n=0,left=0;
        if(detail){
            for(int i=0;i<25;i++){
                if(!Detail.inside(Detail.node(v.focus(),i)))continue;
                n++;if(v.sheet()[i]==-128)left++;
                int u=9+i%5*25,w=8+i/5*25;
                FieldPage.paint(g,data,mode,i,u,w,u+24,w+24,0xff000000);
                int value=v.sheet()[i];g.drawCenteredString(font,value==-128?"?":""+value,u+12,w+8,WHITE);
            }
            g.renderOutline(58,57,26,26,GOLD);
        }else for(int i=0;i<1024;i++){
            if(!Scan.inside(0,i)&&!Archive.known(data,mode,i))continue;
            int u=8+i%32*4,w=7+i/32*4;
            FieldPage.paint(g,data,mode,i,u,w,u+4,w+4,0xff000000);
            if(!Scan.inside(v.sector(),i))g.fill(u,w,u+4,w+4,0x99000000);
        }
        if(!detail)g.renderOutline(70,69,5,5,WHITE);
        var base=BlockPos.of(v.pos());
        if(detail)base=base.offset(Scan.dx(v.focus()),0,Scan.dz(v.focus()));
        label(g,"ГС-1 · "+FieldPage.NAMES[mode]+(detail?" · 32 м":" · 128 м")+(v.fast()?" ×10":""),7,GOLD);
        label(g,v.energy()+" FE / "+(v.fast()?0:(mode+1)*16)+" FE/t",19,WHITE);
        if(!detail)for(int i:Scan.sectors[v.sector()]){n++;if(v.sheet()[i]==Byte.MIN_VALUE)left++;}
        String state=v.fault()!=0?FAULT[v.fault()]:v.ticks()==0?"Снято":!v.run()?(detail?"Ждёт":"Готова"):!v.fast()&&v.energy()<(mode+1)*16?"Нет FE":"Съёмка";
        label(g,state+" · "+(n-left)+"/"+n+" · "+secs/60+":"+(secs%60<10?"0":"")+secs%60,31,MINT);
        label(g,"X "+base.getX()+"   Z "+base.getZ(),43,WHITE);
        String[] actions={detail?"← Обзор 128 м":"Сектор: "+AREAS[v.sector()],v.run()?"Пауза":detail?"Уточнить аномалию":"Сканировать","Копировать"};
        for(int i=0;i<actions.length;i++){
            int yy=i==2?114:56+i*18;g.fill(150,yy,289,yy+16,button(x,y)==i+1?0xff456579:0xff2a4153);
            g.drawString(font,actions[i],154,yy+4,WHITE,false);
        }
        var item=menu.getSlot(0).getItem();
        g.drawString(font,item.isEmpty()?"ГП-1 · зарядка":"ГП-1: "+GpItem.charge(item)+" FE",174,99,MINT,false);
        var r=menu.report;
        label(g,switch(r.get(0)){
            case 1->"Добавл. "+r.get(1)+"  Изм. "+r.get(2);
            case 2->"Вставь ГП-1";case 3->"Архив полон или повреждён";default->"";
        },132,r.get(0)==1?MINT:GOLD);
        String tip=detail?"? — нет замера":"ЛКМ по замеру → 32 м";
        if(!detail&&x>=8&&x<136&&y>=7&&y<135){
            int i=(y-7)/4*32+(x-8)/4;
            if(Detail.allowed(i))tip=FieldPage.values(data,mode,i)+"  "+(base.getX()+Scan.dx(i))+" / "+(base.getZ()+Scan.dz(i));
        }else if(detail&&x>=9&&x<134&&y>=8&&y<133){
            int i=(y-8)/25*5+(x-9)/25;
            tip=Detail.inside(Detail.node(v.focus(),i))?(base.getX()+(i%5-2)*32)+" / "+(base.getZ()+(i/5-2)*32):"За радиусом ГС-1";
        }
        g.drawString(font,tip,8,135,GOLD);
    }
    public void render(GuiGraphics g,int x,int y,float p){super.render(g,x,y,p);renderTooltip(g,x,y);}
}
