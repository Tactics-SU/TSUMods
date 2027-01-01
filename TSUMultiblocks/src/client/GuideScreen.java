package su.tactics.multiblocks.client;

import static su.tactics.multiblocks.client.Projection.*;
import java.util.*;
import java.nio.file.*;
import java.io.IOException;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.fml.loading.FMLPaths;

final class GuideScreen extends Screen {
    @EventBusSubscriber(modid="tsumultiblocks",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    static final class Keys {
        static final KeyMapping OPEN=new KeyMapping("tsumultiblocks.panel",-1,"key.categories.misc");
        static final Path FILE=FMLPaths.CONFIGDIR.get().resolve("tsumultiblocks-client.properties");
        @SubscribeEvent static void register(RegisterKeyMappingsEvent event){
            event.register(OPEN);
            if(!Files.isRegularFile(FILE)) return;
            try(var in=Files.newInputStream(FILE)){
                var p=new Properties();p.load(in);
                connections=Boolean.parseBoolean(p.getProperty("connections","false"));
                enabled=Boolean.parseBoolean(p.getProperty("enabled","true"));
                cumulative=Boolean.parseBoolean(p.getProperty("cumulative","false"));
                filter=Math.floorMod(Integer.parseInt(p.getProperty("filter","0")),3);
                opacity=Math.clamp(Integer.parseInt(p.getProperty("opacity","40")),10,100);
            } catch(IOException|IllegalArgumentException ex){System.getLogger("tsumultiblocks").log(System.Logger.Level.WARNING,"Loading guide settings",ex);}
        }
    }
    int page;
    GuideScreen(){super(tr("panel"));}
    public boolean isPauseScreen(){return false;}
    @Override public void onClose(){
        var p=new Properties();
        p.setProperty("connections",""+connections);
        p.setProperty("enabled",""+enabled);p.setProperty("filter",""+filter);
        p.setProperty("opacity",""+opacity);p.setProperty("cumulative",""+cumulative);
        try(var out=Files.newOutputStream(Keys.FILE)){p.store(out,null);}
        catch(IOException ex){System.getLogger("tsumultiblocks").log(System.Logger.Level.WARNING,"Saving guide settings",ex);}
        invalidate();
        super.onClose();
    }
    void button(int col,int row,Component name,Runnable action,boolean available){
        var b=Button.builder(name,k->{action.run();rebuildWidgets();})
            .bounds(width/2-150+col*101,24+row*21,99,20).build();
        b.active=available;addRenderableWidget(b);
    }
    int capacity(){return Math.max(1,(height-144)/17);}
    int pages(){return Math.max(1,(rows.size()+notes.size()+capacity()-1)/capacity());}
    protected void init(){
        page%=pages();
        button(0,0,tr(enabled?"on":"off"),()->enabled=!enabled,true);
        button(1,0,tr(pinned?"unpin":"pin"),()->pinned=!pinned,pinned||report!=null);
        button(2,0,tr("alpha",opacity),()->opacity=opacity>=100?10:opacity+10,true);
        button(0,1,tr("layers",layerIndex==0?"*":layerIndex,layers.size()),()->layerIndex=(layerIndex+1)%(layers.size()+1),report!=null);
        button(1,1,tr(cumulative?"upto":"single"),()->cumulative=!cumulative,true);
        button(2,1,tr("filter"+filter),()->filter=(filter+1)%3,true);
        button(0,2,manual==null?tr("auto"):name(manual),Projection::cycle,variants.size()>1&&!locked);
        button(1,2,tr(connections?"portsOn":"portsOff"),()->connections=!connections,true);
        if(pages()>1) button(2,2,Component.literal("▶ "+(page+1)+"/"+pages()),()->page++,true);
    }
    public void render(GuiGraphics g,int x,int y,float dt){
        super.render(g,x,y,dt);
        int left=width/2-150;
        g.drawCenteredString(font,title,width/2,8,0xffffff);
        if(rows.isEmpty()&&notes.isEmpty()){
            g.drawCenteredString(font,tr(report==null?"aim":"unloaded"),width/2,99,0xffdc92);return;
        }
        int placed=0,total=0;
        for(var row:rows.values()){placed+=row.placed();total+=row.total();}
        if(!rows.isEmpty()) g.drawString(font,tr("progress",placed,total),left,93,0xffffff);
        if(!rows.isEmpty()) for(int i=0;i<4;i++) g.drawCenteredString(font,tr("col"+i),left+147+43*i,113,0xffdc92);
        int n=0;
        for(var note:notes){
            int i=n++-page*capacity();
            if(i<0||i>=capacity()) continue;
            g.drawString(font,font.plainSubstrByWidth(note.getString(),298),left,128+17*i,0xffdc92);
        }
        for(var pair:rows.entrySet()){
            int i=n++-page*capacity();
            if(i<0||i>=capacity()) continue;
            var r=pair.getValue();var block=pair.getKey();int have=Materials.held(block);
            int yy=126+17*i;
            g.renderItem(block.asItem().getDefaultInstance(),left,yy);
            g.drawString(font,font.plainSubstrByWidth(block.getName().getString(),106),left+18,yy+4,0xffffff);
            int[] values={r.total(),r.placed(),have,r.shortage(have)};
            for(int j=0;j<4;j++) g.drawCenteredString(font,""+values[j],left+147+43*j,yy+4,j==3&&values[j]>0?0xff8278:0xffffff);
        }
        g.drawCenteredString(font,limits==null?tr("suggested"):limits,width/2,height-12,0xffdc92);
    }
}
