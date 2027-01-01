package su.tactics.engineering;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid="tsuengineering",value=Dist.CLIENT)
public final class PanelScreen extends AbstractContainerScreen<PanelMenu> {
    @SubscribeEvent public static void register(RegisterMenuScreensEvent e){
        e.register(PanelMenu.PORT.get(),PanelScreen::new);
        e.register(PanelMenu.DRIVE.get(),PanelScreen::new);
    }
    private PanelScreen(PanelMenu m,Inventory inv,Component name){super(m,inv,name);imageHeight=160;}
    protected void renderBg(GuiGraphics g,float partial,int x,int y){
        g.fill(leftPos,topPos,leftPos+176,topPos+160,0xff192934);
        g.fill(leftPos,topPos,leftPos+176,topPos+2,0xff62dbc5);
        for(var slot:menu.slots)
            g.fill(leftPos+slot.x-1,topPos+slot.y-1,leftPos+slot.x+16,topPos+slot.y+16,0xff0a151d);
    }
    protected void renderLabels(GuiGraphics g,int x,int y){
        g.drawString(font,title,8,7,0xffffffff,false);
        if(!menu.drive){
            int rest=menu.value(0);
            if(rest>0)g.drawCenteredString(font,Component.translatable("port.tsuengineering.reserve",rest),88,57,0xffffc775);
            return;
        }
        for(int i=0;i<3;i++){
            int v=menu.value(i);
            String n=(v/10)+(v%10==0?"":"."+v%10)+(i==0?" RPM":" SU");
            g.drawString(font,Component.translatable("drive.tsuengineering."+i),8,21+i*12,0xffc7d7de,false);
            g.drawString(font,n,168-font.width(n),21+i*12,0xff74ffe3,false);
        }
        g.drawString(font,Component.translatable("drive.tsuengineering.state"+menu.value(3)),8,60,0xffffc775,false);
    }
    public void render(GuiGraphics g,int x,int y,float p){super.render(g,x,y,p);renderTooltip(g,x,y);}
}
