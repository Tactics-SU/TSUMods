package tsu.geology.mod;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import static tsu.geology.mod.AtlasData.GRID;

/** GUI pixels, X east and Z south. Does not intercept buttons, dragging or map zoom. */
final class Layers {
    static final String[] MODES={"Залежи","Провинции","Районы","Глубина","Мощность","Плотность","Состав","Пробы"};
    static int mode;
    static String filter="Все";
    static void reset(){mode=0;filter="Все";}
    static void cycle(MapSheet sheet){
        if(sheet==null)return;
        var ids=new TreeSet<String>();for(var m:sheet.marks())Collections.addAll(ids,m.resources().split("/"));
        filter=filter.equals("Все")?ids.isEmpty()?"Все":ids.first():Objects.requireNonNullElse(ids.higher(filter),"Все");
    }
    private final double cx,cz,s;private final int w,h,mx,my;
    private final Ink ink;
    private String info="",detail="",extra="";
    private int x(double a){return MapCache.pixel(a,cx,s,w);}
    private int y(double a){return MapCache.pixel(a,cz,s,h);}
    private static int color(String id){return switch(id){case "Fe"->0xffff907e;case "Cu"->0xffffc044;case "Coal"->0xffdddddd;default->0xff66ffff;};}
    static int heat(int v){int a=Math.clamp(v,0,100);return 0xb0000000|(a*255/100<<16)|((200-Math.abs(50-a)*2)<<8)|(255-a*225/100);}
    Layers(GuiGraphics g,MapSheet sheet,double cx,double cz,double s,int mx,int my,String status){
        this.cx=cx;this.cz=cz;this.s=s;this.mx=mx;this.my=my;w=g.guiWidth();h=g.guiHeight();ink=new Ink(g);
        if(mode==7)probes();
        else if(sheet!=null){
            if(mode==1)provinces(sheet);
            else fields(sheet);
        }
        ink.end();
        if(mode==0&&s>.4&&sheet!=null)for(var m:sheet.marks()){
            int u=x(m.x()),v=y(m.z());
            if(u>=0&&u<w&&v>=0&&v<h&&(filter.equals("Все")||Arrays.asList(m.resources().split("/")).contains(filter)))
                g.drawString(Minecraft.getInstance().font,m.primary(),u+5,v-4,color(m.primary()));
        }
        panel(g,status);
    }
    private void provinces(MapSheet sheet){
        var v=sheet.view();var data=sheet.atlas();var grid=data.grid();
        for(int j=0;j<GRID;j++)for(int i=0;i<GRID;i++){
            int k=i+j*GRID;var site=data.sites().get(grid[k]);
            int l=x(v.x()-v.rx()+2.*i*v.rx()/GRID),r=x(v.x()-v.rx()+2.*(i+1)*v.rx()/GRID);
            int t=y(v.z()-v.rz()+2.*j*v.rz()/GRID),b=y(v.z()-v.rz()+2.*(j+1)*v.rz()/GRID);
            if(l>=w||t>=h||r<=0||b<=0)continue;
            ink.rect(l,t,r,b,0x64000000|site.color());
            if(i>0&&grid[k]!=grid[k-1])ink.rect(l,t,l+1,b,0xefffffff);
            if(j>0&&grid[k]!=grid[k-GRID])ink.rect(l,t,r,t+1,0xefffffff);
            if(mx>=l&&mx<r&&my>=t&&my<b){info=site.name();extra=site.districts();detail="Сетка ≈ "+(2*v.rx()/GRID)+" × "+(2*v.rz()/GRID)+" м";}
        }
    }
    private void fields(MapSheet sheet){
        var seen=new HashSet<Long>();double nearest=Double.MAX_VALUE;
        for(int k=0;k<sheet.marks().size();k++){
            var m=sheet.marks().get(k);var f=sheet.atlas().fields().get(k);
            if(!filter.equals("Все")&&!Arrays.asList(m.resources().split("/")).contains(filter))continue;
            int u=x(m.x()),v=y(m.z()),color=color(m.primary());
            if(mode==2){
                int a=x(f.x()),b=y(f.z());double rad=s*f.radius();int line=f.start()?0xffffffff:color;
                if(seen.add(((long)f.x()<<32)^(f.z()&0xffffffffL))){
                    for(int i=0;i<48;i++){
                        double t=i*Math.PI/24,t1=(i+1)*Math.PI/24;
                        ink.line((float)(a+rad*Math.cos(t)),(float)(b+rad*Math.sin(t)),(float)(a+rad*Math.cos(t1)),(float)(b+rad*Math.sin(t1)),line);
                    }
                    if(nearest==Double.MAX_VALUE&&Math.hypot(mx-a,my-b)<=rad){info=f.district()+" · R "+f.radius();detail="Центр "+f.x()+", "+f.z();}
                }
            }
            if(u+m.width()*s/2<0||u-m.width()*s/2>w||v+m.length()*s/2<0||v-m.length()*s/2>h)continue;
            int n=f.n(),left=m.x()-m.width()/2,top=m.z()-m.length()/2;
            int i=(int)Math.floor(((mx-w*.5)/s+cx-left)*n/m.width()),j=(int)Math.floor(((my-h*.5)/s+cz-top)*n/m.length());
            boolean hit=f.inside(i,j);double dist=Math.hypot(mx-u,my-v);
            if((hit||dist<=4)&&dist<nearest){
                extra="Размер ≈ "+m.width()+" × "+m.length()+" м";
                nearest=dist;info=(m.quarry()?"Карьер ":"")+m.primary()+"  "+m.x()+", "+m.z();
                detail=mode==2?f.district()+" · R "+f.radius():hit&&mode>=3&&mode<=5?"↓ "+f.value(i,j,0)+" м · ↕ "+f.value(i,j,1)+" м · "+f.value(i,j,2)+"%":f.mix();
            }
            if(mode!=2&&m.width()*s>=6){
                for(int row=0;row<n;row++)for(int col=0;col<n;col++)if(f.inside(col,row)){
                    int l=x(left+col*(double)m.width()/n),r=x(left+(col+1.)*m.width()/n);
                    int t=y(top+row*(double)m.length()/n),b=y(top+(row+1.)*m.length()/n);
                    if(mode>=3&&mode<=5)ink.rect(l,t,r,b,heat(f.value(col,row,mode-3)));
                    if(mode==6)ink.rect(l,t,r,b,0x79000000|(color&0xffffff));
                    if(!f.inside(col-1,row))ink.rect(l,t,l+1,b+1,color);
                    if(!f.inside(col+1,row))ink.rect(r,t,r+1,b+1,color);
                    if(!f.inside(col,row-1))ink.rect(l,t,r+1,t+1,color);
                    if(!f.inside(col,row+1))ink.rect(l,b,r+1,b+1,color);
                }
            }
            if(m.quarry())ink.rect(u-4,v-4,u+4,v+4,0xffffffff);
            ink.rect(u-2,v-2,u+2,v+2,color);
        }
    }
    private void probes(){
        double best=Double.MAX_VALUE;
        for(var p:ProbeOverlay.history){
            int u=x(p.x()+.5),v=y(p.z()+.5),r=Math.max(3,(int)Math.round(8.5*s));
            ink.rect(u-r,v-r,u+r,v+r,0x5355ffcc);ink.rect(u-2,v-2,u+2,v+2,0xffffff55);
            double d=Math.hypot(mx-u,my-v);
            if(Math.abs(mx-u)<=r&&Math.abs(my-v)<=r&&d<best){best=d;info=p.x()+" / "+p.y()+" / "+p.z();var text=p.summary();int split=text.indexOf("  ");detail=split>=0?text.substring(split+2):"";extra=split>=0?text.substring(0,split):text;}
        }
    }
    private void panel(GuiGraphics g,String status){
        var font=Minecraft.getInstance().font;float k=(float)MapCache.panelScale(w);
        g.pose().pushPose();g.pose().translate(w-8-164*k,28,350);g.pose().scale(k,k,1);
        g.fill(0,0,164,104,0xeb101d29);
        g.drawString(font,"G · "+MODES[mode],7,5,0xff75e4c2,false);
        g.drawString(font,"Shift+G: слой",7,18,0xffeeeeee,false);
        if(mode!=1&&mode!=7)g.drawString(font,"Ctrl+G: "+filter,7,30,0xffeeeeee,false);
        if(mode>=3&&mode<=5){
            for(int i=0;i<25;i++)g.fill(7+i*3,43,10+i*3,49,heat(i*100/24));
            g.drawString(font,mode==5?"0…100%":"0…100+ м",87,42,0xffffffff,false);
        }else if(mode==7)g.drawString(font,"Проб: "+ProbeOverlay.history.size(),7,42,0xffeeeeee,false);
        else if(mode!=1){for(int i=0;i<3;i++){String id=new String[]{"Fe","Cu","Coal"}[i];g.drawString(font,id,7+i*34,42,color(id),false);}}
        g.drawString(font,font.plainSubstrByWidth(info.isEmpty()?(mode==7?"Наведи на пробу":status):info,150),7,57,0xffeeeeee,false);
        g.drawString(font,font.plainSubstrByWidth(detail,150),7,69,0xffbbccdd,false);
        g.drawString(font,font.plainSubstrByWidth(extra,150),7,81,0xffeeeeee,false);
        g.drawString(font,mode==7?"Факт · момент удара":mode>=3&&mode<=5?"Модель · от опоры":"План · не остаток",7,93,0xff99aabb,false);
        g.pose().popPose();
    }
}
