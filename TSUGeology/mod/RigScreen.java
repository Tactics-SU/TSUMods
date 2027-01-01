package tsu.geology.mod;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid="tsugeology",value=Dist.CLIENT)
public final class RigScreen extends AbstractContainerScreen<RigMenu> {
    private static final int TEXT=0xffe6f4ea,MINT=0xff77ffce,GOLD=0xffffbe49;
    private record Key(int id,int x,int y,int width,String label){}
    private static final Key[] keys={new Key(1,12,71,106,"start"),new Key(7,124,71,148,"pack")};
    @SubscribeEvent public static void register(RegisterMenuScreensEvent e){e.register(RigMenu.TYPE.get(),RigScreen::new);}
    private RigScreen(RigMenu m,Inventory inv,Component name){super(m,inv,name);imageWidth=284;imageHeight=222;}
    int d(int i){return menu.data.get(i);}
    private static Component tr(String id,Object...args){return Component.translatable("geo.rb."+id,args);}
    protected void renderBg(GuiGraphics g,float partial,int x,int y){
        g.fill(leftPos,topPos,leftPos+imageWidth,topPos+imageHeight,0xff152535);g.fill(leftPos,topPos,leftPos+imageWidth,topPos+2,MINT);
        for(var slot:menu.slots){int u=leftPos+slot.x,v=topPos+slot.y;
            g.fill(u-1,v-1,u+17,v+17,slot.index<4?GOLD:0xff506372);g.fill(u,v,u+16,v+16,0xff091620);}
    }
    private boolean enabled(int id){return d(6)==0||id==1;}
    public boolean mouseClicked(double x,double y,int key){
        if(key==0&&menu.getCarried().isEmpty())for(var b:keys)if(enabled(b.id)&&isHovering(b.x,b.y,b.width,16,x,y)){
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,b.id);return true;}
        return super.mouseClicked(x,y,key);
    }
    protected void renderLabels(GuiGraphics g,int mx,int my){
        int n=d(1),fe=d(4)+1000*d(5);
        g.drawString(font,title,12,8,GOLD);g.drawString(font,tr("state."+d(0)),101,8,d(0)==10?MINT:TEXT);
        g.drawString(font,tr("depth",n==0?"—":n-1,n==0?"—":d(2)-n+1,d(3)<0?"—":d(2)-d(3),d(9)),12,23,TEXT);
        g.drawString(font,tr("supply",n,d(8),d(3)+1),12,36,TEXT);
        g.drawString(font,fe+" / "+Bore.CAP+" FE   ·   "+d(7)+" FE/t",12,49,MINT);
        g.fill(12,61,272,65,0xff081016);g.fill(12,61,12+260*n/Math.max(1,Math.max(n,d(3)+1)),65,GOLD);
        for(var b:keys){boolean active=enabled(b.id);
            g.fill(b.x,b.y,b.x+b.width,b.y+16,!active?0xff24313f:isHovering(b.x,b.y,b.width,16,mx,my)?0xff367d79:0xff365263);
            Component text=b.id==1&&d(6)!=0?tr("pause"):b.id==1||b.id==4||b.id==7?tr(b.label):Component.literal(b.label);
            g.drawCenteredString(font,text,b.x+b.width/2,b.y+4,active?TEXT:0xff7992a2);
        }
        g.drawString(font,tr("notice."+(d(11)>0&&d(10)==0?8:d(10))),12,90,GOLD);
        g.drawString(font,tr("bit"),161,102,TEXT);
        g.drawString(font,tr("rods"),12,102,TEXT);g.drawString(font,tr("case"),87,102,TEXT);g.drawString(font,tr("core"),241,102,TEXT);
    }
    public void render(GuiGraphics g,int x,int y,float partial){super.render(g,x,y,partial);renderTooltip(g,x,y);}
}
