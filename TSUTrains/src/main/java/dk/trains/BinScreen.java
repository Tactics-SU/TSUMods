package dk.trains;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

final class BinScreen extends AbstractContainerScreen<BinMenu> {
    static void init(IEventBus bus) {
        bus.addListener((RegisterMenuScreensEvent e)->{
            e.register(BinMenu.TYPE.get(),BinScreen::new);
            e.register(TankMenu.TYPE.get(),TankScreen::new);
        });
    }
    BinScreen(BinMenu menu,Inventory inv,Component title) {
        super(menu,inv,title);
        imageWidth=254;
        imageHeight=196;
    }
    @Override public void render(GuiGraphics g,int x,int y,float partial) {
        super.render(g,x,y,partial);
        renderTooltip(g,x,y);
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        int x=leftPos,y=topPos;
        g.fill(x-2,y-2,x+256,y+198,0xff121b20);
        g.fill(x,y,x+254,y+196,0xff25333a);
        g.fill(x,y,x+254,y+25,0xff12646b);
        g.fill(x,y+24,x+254,y+26,0xffefa041);
        for(int i=0;i<menu.visible;i++) {
            int cx=x+menu.getSlot(i).x+8;
            boolean selected=i==menu.focus;
            g.fill(cx-28,y+31,cx+28,y+89,selected?0xff42777c:0xff405059);
            g.fill(cx-28,y+31,cx+28,y+33,selected?0xffffad48:0xff748c92);
            int filled=Math.min(46,menu.amount(i)*46/menu.capacities[i]);
            g.fill(cx-23,y+81,cx+23,y+84,0xff182126);
            g.fill(cx-23,y+81,cx-23+filled,y+84,0xffffad48);
        }
        for(var slot:menu.slots) {
            g.fill(x+slot.x-1,y+slot.y-1,x+slot.x+17,y+slot.y+17,0xff72838a);
            g.fill(x+slot.x-1,y+slot.y-1,x+slot.x+16,y+slot.y+16,0xff142127);
        }
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {
        g.drawString(font,title,8,9,0xffffffff);
        g.drawString(font,playerInventoryTitle,38,98,0xffd0dedf);
        for(int i=0;i<menu.visible;i++) {
            int cx=menu.getSlot(i).x+8;
            g.drawString(font,menu.sectionLabel==null?""+(i+1):menu.sectionLabel,cx-23,37,0xfff8d08b);
            g.drawCenteredString(font,Integer.toString(menu.amount(i)),cx,60,0xffffffff);
            g.drawCenteredString(font,"/ "+menu.capacities[i],cx,71,0xffc7dadf);
        }
    }
}
