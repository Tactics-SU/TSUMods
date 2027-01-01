package tsu.geology.mod;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import tsu.geology.mod.api.CoreSample;

/** A field desk: compare only boxes physically present when the player opens it. */
@EventBusSubscriber(modid="tsugeology",value=Dist.CLIENT)
public final class CoreJournal extends Screen {
    private static final int LIGHT=0xffd9ebf5,GOLD=0xffffc456,MINT=0xff74efce;
    private final List<CoreSample> cores=new ArrayList<>();
    private int selected,first,scroll,zoom=1,centre;
    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn e){
        CoreBox.display=(p,c)->Minecraft.getInstance().setScreen(new CoreJournal(p,c));
    }
    private Screen parent;
    CoreJournal(Screen parent,List<CoreSample> history){
        super(Component.literal("История скважины"));this.parent=parent;
        cores.addAll(history);cores.sort(java.util.Comparator.comparingInt(CoreSample::lastDepth).thenComparing(CoreSample::bottom));
        selected=cores.size()-1;var c=cores.getLast();centre=c.collar().getY()-c.lastDepth()/2;
    }
    public void onClose(){if(parent!=null)minecraft.setScreen(parent);else super.onClose();}
    private CoreJournal(Player p,CoreSample held){
        super(tr("journal"));cores.add(held);
        // Only the explicit GP history view may contain multiple observations.
        centre=held.collar().getY()-held.lastDepth()/2;
    }
    static Component tr(String id,Object...args){return Component.translatable("geo.rb."+id,args);}
    static int color(String s){return switch(s){
        case Bore.ROCK->0xff738697;case Bore.HARD->0xff45536b;case Bore.SOIL->0xffac8159;
        case Bore.AIR->0xff030608;case Bore.FLUID->0xff2084ec;case Bore.LOST->0xffc15e84;
        case "+Fe"->0xffff994c;case "+Cu"->MINT;case "+Coal"->0xffeeeeee;default->GOLD;
    };}
    static Component name(String s){return s.startsWith("+")?Component.literal(s.substring(1)):tr(s);}
    private int columns(){return cores.size()==1?1:Math.clamp((width-209)/91,1,6);}
    private int pitch(){return (width-209)/columns();}
    private int rows(){return Math.max(1,(height-101)/11);}
    private int topY(){int high=Integer.MIN_VALUE;for(var c:cores)high=Math.max(high,c.collar().getY());return high;}
    private int lowY(){int low=Integer.MAX_VALUE;for(var c:cores)low=Math.min(low,c.collar().getY()-c.lastDepth());return low;}
    private double scale(){return (height-95.0)*zoom/(topY()-lowY()+4);}
    private int origin(){return zoom==1?topY()+1:centre+(int)((height-95)/scale()/2);}
    private int y(int elevation){return 52+(int)Math.floor((origin()-elevation)*scale());}
    private void select(int n){
        selected=Math.clamp(n,0,cores.size()-1);scroll=0;
        if(selected<first)first=selected;if(selected>=first+columns())first=selected-columns()+1;
    }
    protected void init(){select(selected);}
    public boolean mouseClicked(double x,double y,int key){
        if(key==0){
            if(y<23){if(x<32)select(selected-1);else if(x>=130&&x<160)select(selected+1);return true;}
            if(x>=205){select(first+(int)(x-205)/pitch());return true;}
            int i=scroll+((int)y-66)/11;var c=cores.get(selected);
            if(y>=66&&i<c.intervals().size()){var a=c.intervals().get(i);centre=c.collar().getY()-(a.from()+a.to())/2;zoom=3;return true;}
        }
        return super.mouseClicked(x,y,key);
    }
    public boolean mouseScrolled(double x,double y,double dx,double dy){
        int dir=dy>0?1:-1;
        if(x<205)scroll=Math.clamp(scroll-dir*3,0,Math.max(0,cores.get(selected).intervals().size()-rows()));
        else {centre=origin()-(int)((y-52)/scale());zoom=Math.clamp(zoom+dir,1,10);}
        return true;
    }
    public boolean isPauseScreen(){return false;}
    public void render(GuiGraphics g,int mx,int my,float delta){
        g.fill(0,0,width,height,0xf5101c27);var active=cores.get(selected);var p=active.collar();
        if(cores.size()>1){
        g.fill(7,5,32,21,0xff365263);g.fill(130,5,160,21,0xff365263);
        g.drawString(font,"<",16,9,MINT);g.drawString(font,">",141,9,MINT);
        g.drawString(font,"#"+(selected+1)+" / "+cores.size(),42,9,GOLD);}
        g.drawString(font,title,cores.size()>1?172:9,9,MINT);
        g.drawString(font,p.toShortString(),9,26,GOLD);
        g.drawString(font,"0…"+active.lastDepth()+" m · "+tr(active.bottom()?"stop":"unknown").getString(),9,39,LIGHT);
        g.drawString(font,tr("guide"),9,53,MINT);
        for(int i=0;i<rows()&&i+scroll<active.intervals().size();i++){
            var a=active.intervals().get(i+scroll);int v=66+i*11;
            if(my>=v&&my<v+11&&mx<175)g.fill(4,v-1,174,v+9,0xff29404e);
            g.fill(7,v,12,v+8,color(a.material()));g.drawString(font,a.from()+"…"+a.to(),16,v,LIGHT);
            g.drawString(font,""+(p.getY()-a.from()),70,v,LIGHT);g.drawString(font,name(a.material()),100,v,a.material().startsWith("+")?GOLD:LIGHT);
        }
        g.enableScissor(174,52,width,height-39);
        int step=1;while(step*scale()<16)step*=2;
        for(int h=Math.floorDiv(origin(),step)*step;y(h)<height-38;h-=step){int v=y(h);g.drawString(font,""+h,175,v,LIGHT);g.fill(199,v,width,v+1,0xff365263);}
        for(int i=0;i<columns()&&i+first<cores.size();i++){
            var c=cores.get(i+first);int x=205+pitch()*i+pitch()/2,top=c.collar().getY();
            int end=y(top-c.lastDepth()-1);
            if(!c.bottom())for(int k=Math.max(52,end);k<height-39;k+=6)g.fill(x-12,k,x+12,k+1,0xff546777);
            else g.fill(x-14,end,x+14,end+2,GOLD);
            for(int pass=0;pass<2;pass++)for(var a:c.intervals())if(a.material().startsWith("+")==(pass==1)){
                int v=y(top-a.from());g.fill(x-12,v,x+12,Math.max(v+1,y(top-a.to()-1)),color(a.material()));
            }
        }
        g.disableScissor();
        for(int i=0;i<columns()&&i+first<cores.size();i++){
            var c=cores.get(i+first);int x=205+pitch()*i+pitch()/2,ink=i+first==selected?GOLD:LIGHT;
            g.drawCenteredString(font,"#"+(i+first+1)+"  Y"+c.collar().getY(),x,26,ink);
            g.drawCenteredString(font,c.collar().getX()+" / "+c.collar().getZ(),x,39,ink);
        }
        g.drawString(font,tr("help"),8,height-29,LIGHT);g.drawString(font,tr("legend"),8,height-16,MINT);
    }
}
