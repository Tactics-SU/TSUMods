package tsu.geology.mod;

import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import tsu.geology.mod.api.CoreSample;

/** A broken section along the selected collars. Independent horizontal and vertical scales. */
final class Transect extends Screen {
    private static final int LIGHT=0xffdcecf2,MINT=0xff77ffce,GOLD=0xffffbe49;
    final Screen parent;
    final List<CoreSample> wells;
    final double[] metres;
    final int top,bottom;
    private boolean hypothesis;
    record Link(String material,int fromY,int toY){}
    static List<Link> links(CoreSample a,CoreSample b){
        var first=new LinkedHashMap<String,Integer>();var out=new ArrayList<Link>();
        for(var band:a.intervals())if(band.material().startsWith("+"))first.putIfAbsent(band.material(),a.collar().getY()-band.from());
        for(var band:b.intervals()){
            var h=first.remove(band.material());
            if(h!=null)out.add(new Link(band.material(),h,b.collar().getY()-band.from()));
        }
        return out;
    }
    public boolean mouseClicked(double x,double y,int key){
        if(key==0&&x>=width-147&&x<width-6&&y>=3&&y<20){hypothesis=!hypothesis;return true;}
        return super.mouseClicked(x,y,key);
    }
    static double[] distances(List<CoreSample> cores){
        double[] d=new double[cores.size()];
        for(int i=1;i<d.length;i++){
            var a=cores.get(i-1).collar();var b=cores.get(i).collar();
            d[i]=d[i-1]+Math.hypot((double)b.getX()-a.getX(),(double)b.getZ()-a.getZ());
        }
        return d;
    }
    Transect(Screen parent,List<CoreSample> cores){
        super(Component.literal("Разрез по скважинам"));this.parent=parent;wells=List.copyOf(cores);metres=distances(wells);
        top=wells.stream().mapToInt(c->c.collar().getY()).max().orElseThrow()+1;
        bottom=wells.stream().mapToInt(c->c.collar().getY()-c.lastDepth()).min().orElseThrow()-2;
    }
    public void onClose(){minecraft.setScreen(parent);}
    public boolean isPauseScreen(){return false;}
    private int x(int i){return 48+(int)Math.round((width-83)*metres[i]/Math.max(1,metres[metres.length-1]));}
    private int y(int elevation){return 46+(int)Math.floor((height-102.0)*(top-elevation)/(top-bottom));}
    private int radius(int i){
        int gap=32;if(i>0)gap=Math.min(gap,x(i)-x(i-1));if(i+1<wells.size())gap=Math.min(gap,x(i+1)-x(i));
        return Math.clamp(gap/3,1,11);
    }
    public void render(GuiGraphics g,int mx,int my,float delta){
        g.fill(0,0,width,height,0xff0a1620);g.drawString(font,title,8,7,MINT);
        g.drawString(font,"Y ↑  ·  Путь по точкам, м →  ·  Масштабы осей разные",8,23,LIGHT);
        int step=1;while(y(top-step)-y(top)<15)step*=2;
        for(int h=Math.floorDiv(top,step)*step;h>=bottom;h-=step){
            int v=y(h);g.drawString(font,""+h,5,v-4,LIGHT);g.fill(32,v,width-8,v+1,0xff365263);
        }
        g.fill(width-147,3,width-6,20,hypothesis?0xff785628:0xff2a4153);
        g.drawCenteredString(font,"Гипотеза: "+(hypothesis?"вкл ?":"выкл"),width-76,7,GOLD);
        if(hypothesis)for(int i=1;i<wells.size();i++)for(var link:links(wells.get(i-1),wells.get(i))){
            int l=x(i-1),r=x(i),a=y(link.fromY),b=y(link.toY);
            for(int u=l+radius(i-1)+2;u<r-radius(i);u+=6){
                int v=a+(int)Math.round((double)(b-a)*(u-l)/(r-l));
                g.fill(u,v,u+3,v+1,CoreJournal.color(link.material));
            }
            if(r-l>44)g.drawCenteredString(font,"?",(l+r)/2,(a+b)/2-9,GOLD);
        }
        int label=-1,near=-1,best=15;
        for(int i=0;i<wells.size();i++){
            var c=wells.get(i);int x=x(i),r=radius(i),start=c.collar().getY(),end=y(start-c.lastDepth()-1);
            if(Math.abs(x-mx)<best){near=i;best=Math.abs(x-mx);}
            if(x-18>label){
                g.drawCenteredString(font,"#"+(i+1),x,35,GOLD);
                String distance=Long.toString(Math.round(metres[i]));g.drawCenteredString(font,distance,x,height-50,LIGHT);label=x+font.width(distance)/2;
            }
            if(c.bottom())g.fill(x-r-1,end,x+r+1,end+2,GOLD);
            else for(int k=end;k<height-55;k+=4)g.fill(x-r,k,x+r,k+1,0xff66849c);
            for(int pass=0;pass<2;pass++)for(var a:c.intervals())if(a.material().startsWith("+")== (pass==1)){
                int v=y(start-a.from());g.fill(x-r,v,x+r,Math.max(v+1,y(start-a.to()-1)),CoreJournal.color(a.material()));
            }
        }
        String info=hypothesis?"Пунктир: первые включения · связь не доказана":"Наведи на колонку: координаты, путь и интервал";
        if(near>=0){
            var c=wells.get(near);int h=c.collar().getY();
            info="#"+(near+1)+"  "+c.collar().toShortString()+" · "+String.format(Locale.ROOT,"%.1f м",metres[near]);
            for(var a:c.intervals())if(my>=y(h-a.from())&&my<Math.max(y(h-a.from())+1,y(h-a.to()-1)))
                info="#"+(near+1)+" · "+CoreJournal.name(a.material()).getString()+"  Y "+(h-a.from())+"…"+(h-a.to())+" · глубина "+a.from()+"…"+a.to()+" м";
        }
        g.drawString(font,info,8,height-33,MINT);g.drawString(font,"Штрихи: ниже неизвестно · золото: упор · Esc: карта",8,height-18,LIGHT);
    }
}
