package tsu.geology.mod;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import static tsu.geology.mod.Probe.*;
import static org.lwjgl.glfw.GLFW.*;

/** A fixed snapshot. Browsing sections does not query the server. */
final class Sections extends Screen {
    private final Probe probe;
    private int axis,dy;
    private boolean outline=true;
    private static final String[] MATERIAL={"Не обследовано","Воздух","Порода","Грунт","Жидкость","Прочее"};
    private static final int[] COLORS={0xff905aca,0xff152333,0xff636c76,0xff906339,0xff308acd,0xff38323c};
    Sections(Probe p){super(Component.literal("Разрез пробы"));probe=p;}
    public boolean isPauseScreen(){return false;}
    public boolean keyPressed(int key,int scan,int mods){
        switch(key){
            case GLFW_KEY_V -> axis=(axis+1)%3;
            case GLFW_KEY_P -> outline=!outline;
            case GLFW_KEY_UP -> dy=Math.min(R,dy+1);
            case GLFW_KEY_DOWN -> dy=Math.max(-DOWN,dy-1);
            case GLFW_KEY_F8 -> {return true;}
            default -> {return super.keyPressed(key,scan,mods);}
        }
        return true;
    }
    private int color(int c){
        if(c<ORE)return COLORS[c];
        return switch(probe.ores().get(c-ORE)){case "Fe"->0xffff8160;case "Cu"->0xffffc840;case "Coal"->0xffeeeeee;default->0xff55eeee;};
    }
    public void render(GuiGraphics g,int mx,int my,float tick){
        g.fill(0,0,width,height,0xf00c1620);
        int rows=axis==2?SIDE:DOWN+R+1,unit=Math.max(2,Math.min((height-34)/rows,(width-186)/SIDE));
        int left=(width-SIDE*unit-156)/2,top=(height-rows*unit)/2,x=left+SIDE*unit+12;
        var ink=new Ink(g);String hit="",coords="";
        for(int j=0;j<rows;j++)for(int i=0;i<SIDE;i++){
            int dx=axis==1?0:i-R,dz=axis==0?0:axis==1?i-R:j-R,h=axis==2?dy:R-j;
            int c=probe.cell(dx,h,dz),u=left+i*unit,v=top+j*unit;
            ink.rect(u,v,u+unit,v+unit,color(c));
            if(outline&&probe.planned(dx,h,dz)){
                ink.rect(u,v,u+unit,v+unit,0x33ffff00);
                if(c>=ORE)ink.rect(u,v,u+unit,v+1,0xffffee66);
            }
            if(dx==0&&h==0&&dz==0)ink.rect(u,v,u+unit,v+unit,0xff77ff99);
            if(mx>=u&&mx<u+unit&&my>=v&&my<v+unit){
                coords=(probe.x()+dx)+" / "+(probe.y()+h)+" / "+(probe.z()+dz);
                hit=(c>=ORE?probe.ores().get(c-ORE):MATERIAL[c])+(probe.planned(dx,h,dz)?" · тело":"");
            }
        }
        ink.end();
        if(axis!=2||dy>=-R)g.renderOutline(left-1,top-1,SIDE*unit+2,SIDE*unit+2,0xffffffff);
        g.drawString(font,axis==2?"XZ · Y="+(probe.y()+dy):axis==0?"XY · запад → восток":"ZY · север → юг",left,top-12,0xff88ffdd);
        if(axis!=2)g.drawString(font,"Y="+(probe.y()-DOWN),left,top+rows*unit+3,0xffdddddd);
        String[] lines={"СНИМОК · "+(axis==2?"XZ":axis==0?"XY":"ZY"),"V: смена среза","↑ ↓: Y для XZ","P: тело "+(outline?"вкл.":"выкл."),"Esc: закрыть","","Белая рамка: проба","Зелёный: удар","Жёлтый: модель","Фиолетовый: нет данных","Fe / Cu / Coal","",coords,hit};
        int y=(height-lines.length*11)/2;
        for(String line:lines){g.drawString(font,line,x,y,0xffdddddd);y+=11;}
    }
}
