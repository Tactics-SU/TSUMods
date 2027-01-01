package su.tactics.research;

import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import su.tactics.engineering.api.*;
import static su.tactics.research.CenterMenu.*;

final class CenterScreen extends AbstractContainerScreen<CenterMenu> {
    private static final int TEXT=0xffeefafa,MINT=0xff6aeccc,DIM=0xffaac5d6,WARN=0xffffbb72;
    CenterScreen(CenterMenu menu,Inventory inv,Component title) {
        super(menu,inv,title); imageWidth=308; imageHeight=224;
    }
    private String tr(String key,Object... values) { return Center.message(key,values).getString(); }
    private void line(GuiGraphics g,String text,int x,int y,int width,int color) {
        if(font.width(text)>width) text=font.plainSubstrByWidth(text,width-9)+"…";
        g.drawString(font,text,x,y,color,false);
    }
    private void button(GuiGraphics g,int x,int y,int w,String label,boolean enabled) {
        g.fill(x,y,x+w,y+18,enabled?0xff20574f:0xff2a404f);
        line(g,label,x+Math.max(3,(w-font.width(label))/2),y+5,w-5,enabled?TEXT:DIM);
    }
    private boolean free(int k) { return menu.value(k+3)==0 && menu.value(k+6)>0 && menu.value(3)<menu.value(4); }
    @Override protected void renderLabels(GuiGraphics g,int x,int y) {}
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        g.pose().pushPose(); g.pose().translate(leftPos,topPos,0);
        g.fill(0,0,imageWidth,imageHeight,0xff152735); g.fill(0,0,imageWidth,2,MINT);
        line(g,title.getString(),8,12,190,TEXT);
        button(g,204,7,96,Component.translatable("tree.tsuresearch.back").getString(),true);
        line(g,tr("places",menu.value(3),menu.value(4))+"    "+menu.value(5)+" / "+menu.value(6)+" FE",8,31,222,DIM);
        line(g,"+"+menu.value(7)+"%",251,31,48,MINT);
        int state=menu.value(8);
        String key=state<0?"invalid":Service.State.values()[state].name().toLowerCase(Locale.ROOT);
        line(g,tr(key),8,45,190,menu.value(7)>0?MINT:WARN);
        line(g,tr("net_"+DataNetwork.State.values()[menu.value(9)].name().toLowerCase(Locale.ROOT)),202,45,98,DIM);
        for(int i=0;i<menu.value(2);i++) {
            int k=HEADER+i*STRIDE,y=60+22*i;
            int status=menu.value(k+6),binding=menu.value(k+3);
            boolean ours=binding==1;
            g.fill(6,y,302,y+21,i%2==0?0xff253c4c:0xff203442);
            line(g,menu.value(k)+" "+menu.value(k+1)+" "+menu.value(k+2),9,y+6,108,ours?MINT:TEXT);
            String field=status>0?DeskScreen.field(menu.value(k+4))+" ×"+menu.value(k+5):"—";
            line(g,field,120,y+1,102,TEXT);
            String detail=status<=0?tr(status==0?"lost":"foreign"):
                Component.translatable("machine.tsuresearch."+WorkResult.State.values()[status-1].name().toLowerCase(Locale.ROOT)).getString();
            if(status>0) detail=String.format(Locale.ROOT,"×%.2f ",Math.sqrt(menu.value(k+5))*(ours?1+menu.value(7)/100.0:1))+detail;
            line(g,detail,120,y+11,102,status>0?DIM:WARN);
            button(g,225,y+1,74,tr(ours?"detach":binding==2?"taken":"attach"),ours||free(k));
        }
        if(menu.value(2)==0) line(g,tr("wires"),10,98,286,DIM);
        button(g,8,198,28,"<",menu.value(0)>0);
        line(g,(menu.value(0)+1)+" / "+menu.value(1),43,203,62,TEXT);
        button(g,108,198,28,">",menu.value(0)+1<menu.value(1));
        button(g,205,198,95,tr("refresh"),true);
        g.pose().popPose();
    }
    @Override public boolean mouseClicked(double mx,double my,int button) {
        double x=mx-leftPos,y=my-topPos;
        int action=0;
        if(button==0 && x>=0 && x<300) {
            if(x>=204 && y>=7 && y<25) action=TREE;
            if(y>=198 && y<216) {
                if(x>=8 && x<36 && menu.value(0)>0) action=PREV;
                if(x>=108 && x<136 && menu.value(0)+1<menu.value(1)) action=NEXT;
                if(x>=205) action=REFRESH;
            }
            if(x>=225 && x<299 && y>=61 && (y-61)%22<18) {
                int i=(int)((y-61)/22),k=HEADER+i*STRIDE;
                if(i<menu.value(2)) {
                    if(menu.value(k+3)==1) action=DROP+i;
                    else if(free(k)) action=ADD+i;
                }
            }
        }
        if(action==0) return super.mouseClicked(mx,my,button);
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId,action); return true;
    }
}
