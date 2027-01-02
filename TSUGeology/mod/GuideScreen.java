package tsu.geology.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

@EventBusSubscriber(modid="tsugeology",value=Dist.CLIENT)
public final class GuideScreen extends Screen {
    private static final int PAPER=0xfff1e7ca,INK=0xff233431,GREEN=0xff176251,RED=0xff993f25;
    private int page,scroll,left,top,w,h,max;
    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn e){FieldGuide.open=()->Minecraft.getInstance().setScreen(new GuideScreen());}
    private GuideScreen(){super(Component.literal("Полевой справочник геолога"));}
    protected void init(){w=Math.min(width-12,400);h=Math.min(height-10,340);left=(width-w)/2;top=(height-h)/2;}
    private void go(int n){page=Math.clamp(n,0,FieldGuide.chapters.size());scroll=0;}
    private int pitch(){return Math.min(16,(h-66)/FieldGuide.chapters.size());}
    public boolean mouseClicked(double x,double y,int key){
        if(key!=0||x<left||x>=left+w||y<top||y>=top+h)return false;
        if(y>=top+h-24){go(x<left+70?page-1:x>=left+w-70?page+1:0);return true;}
        if(page==0&&y>=top+42&&y<top+42+pitch()*FieldGuide.chapters.size()){go(1+(int)(y-top-42)/pitch());return true;}
        return false;
    }
    public boolean mouseScrolled(double x,double y,double dx,double dy){scroll=Math.clamp(scroll-(int)Math.signum(dy)*3,0,max);return true;}
    private void diagram(GuiGraphics g,int x,int y){
        int stone=0xff788784,ore=0xffed9033;
        if(page==11){
            for(int i=0;i<40;i++)g.fill(x+i,y+9,x+i+1,y+26,GridView.color(i*200/39-100));
            g.drawString(font,"-   0   +",x,y+28,INK,false);
        }else if(page==5||page==7||page==6){
            int side=page==6?5:3,pitch=40/side;
            for(int j=0;j<side;j++)for(int i=0;i<side;i++){
                if(page==7&&j>0&&i!=1)continue;
                int a=x+i*pitch,b=y+j*pitch;
                int col=page==6?Archive.color(0,95-6*((i-3)*(i-3)+(j-2)*(j-2))):i==1&&j==1?ore:page==7&&j==2?GREEN:stone;
                g.fill(a,b,a+pitch-1,b+pitch-1,col);
            }
        }else if(page==3){
            for(int i=0;i<3;i++)g.fill(x,y+i*13,x+36-i*6,y+i*13+9,0xff000000|Archive.COLORS[i]);
        }else if(page==4){
            for(int i=0;i<8;i++)g.fill(x+i*5,y+38-(8-i)*(8-i)/2,x+i*5+4,y+39,GREEN);
        }else if(page==8||page==9){
            for(int i=0;i<(page==8?1:2);i++){
                int a=x+6+22*i;g.fill(a,y,a+8,y+40,stone);g.fill(a,y+9+i*9,a+8,y+15+i*9,ore);
                if(page==8){g.fill(a,y+25,a+8,y+30,0xff2084ec);g.fill(a,y+34,a+8,y+39,0xff239e83);}
            }
            if(page==9)g.drawString(font,"?",x+18,y+12,RED,false);
        }else{
            g.fill(x,y+9,x+40,y+38,stone);g.fill(x,y+7,x+40,y+10,GREEN);
            g.fill(x+8,y+26,x+32,y+31,ore);g.fill(x+13,y+23,x+26,y+34,ore);
            if(page==2)g.renderOutline(x+10,y,20,20,INK);
            else if(page==1){g.fill(x+9,y+7,x+31,y+13,PAPER);g.fill(x+14,y+13,x+26,y+19,PAPER);}
            else g.drawCenteredString(font,"?",x+20,y+1,0xffffffff);
        }
    }
    public void render(GuiGraphics g,int mx,int my,float delta){
        int l=left,t=top,b=t+h,r=l+w;
        g.fill(l,t,r,b,PAPER);g.renderOutline(l,t,w,h,GREEN);
        var c=page==0?null:FieldGuide.chapters.get(page-1);
        g.drawString(font,page==0?title.getString():page+". "+c.title(),l+12,t+10,GREEN,false);
        if(page==0){
            g.drawString(font,"Том I · Разведка месторождений",l+12,t+25,RED,false);
            for(int i=0;i<FieldGuide.chapters.size();i++){
                int v=t+42+i*pitch();if(my>=v&&my<v+pitch())g.fill(l+9,v,r-9,v+pitch()-1,0xffdfd1ac);
                g.drawString(font,(i+1)+". "+FieldGuide.chapters.get(i).title(),l+16,v+3,INK,false);
            }
        }else{
            diagram(g,l+13,t+26);int v=t+29;
            for(var line:font.split(Component.literal(c.caption()),w-82)){g.drawString(font,line,l+64,v,RED,false);v+=11;}
            var lines=font.split(Component.literal(c.text()),w-32);int rows=(h-103)/11;
            max=Math.max(0,lines.size()-rows);scroll=Math.min(scroll,max);
            for(int i=0;i<rows&&i+scroll<lines.size();i++)g.drawString(font,lines.get(i+scroll),l+13,t+73+i*11,INK,false);
            if(max>0){int a=t+73+(rows*11-10)*scroll/max;g.fill(r-9,a,r-6,a+10,GREEN);g.drawString(font,"Колесо ↕",r-68,t+10,RED,false);}
        }
        g.fill(l+2,b-24,r-2,b-2,0xffd9cba7);
        if(page>0)g.drawString(font,"< Назад",l+12,b-17,GREEN,false);
        g.drawString(font,"Оглавление",l+w/2-29,b-17,INK,false);
        if(page<FieldGuide.chapters.size())g.drawString(font,"Далее >",r-55,b-17,GREEN,false);
    }
}
