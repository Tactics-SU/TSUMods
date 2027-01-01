package su.tactics.research;

import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import su.tactics.engineering.api.WorkResult;

@EventBusSubscriber(modid="tsuresearch",value=Dist.CLIENT)
public final class DeskScreen extends AbstractContainerScreen<DeskMenu> {
    private static final int TEXT=0xffecf6f7,DIM=0xffafc5d0,OK=0xff69ead0,WARN=0xffffbe80,BAD=0xffff837c;
    private ItemStack tip=ItemStack.EMPTY;
    private int held=-1;
    private boolean pressed;

    @SubscribeEvent public static void register(RegisterMenuScreensEvent e) {
        e.register(DeskMenu.CENTER.get(),CenterScreen::new);
        e.register(DeskMenu.TREE.get(),TreeScreen::new);
        e.register(DeskMenu.TYPE.get(),DeskScreen::new);
        e.register(DeskMenu.MONITOR.get(),DeskScreen::new);
    }
    private DeskScreen(DeskMenu menu,Inventory inv,Component name) {
        super(menu,inv,name);
        imageWidth=304;
        imageHeight=menu.monitor?224:238;
        inventoryLabelX=71;
        inventoryLabelY=145;
    }
    @Override protected void init() {
        super.init();
        pressed=false;
        held=-1;
    }
    static boolean inside(double x,double y) { return x>=132 && x<294 && y>=33 && y<56; }
    private void send(int action) { minecraft.gameMode.handleInventoryButtonClick(menu.containerId,action); }
    @Override public boolean mouseClicked(double mx,double my,int button) {
        double x=mx-leftPos,y=my-topPos;
        if(button==0 && menu.getCarried().isEmpty()) {
            if(menu.value(69)>0 && x>=10 && x<294 && y>=65 && y<78) {
                pressed=true; held=-1; send(0); return true;
            }
            if(x>=148 && x<242 && y>=7 && y<28) {
                pressed=true; held=-1; send(1); return true;
            }
            if(!menu.monitor && menu.value(59)!=0 && x>=10 && x<198 && y>=141 && y<156) {
                pressed=true; send(2); return true;
            }
            if(!menu.monitor && inside(x,y) && menu.value(0)==1 && menu.value(73)==0) {
                pressed=true; held=menu.pulseButton(); return true;
            }
        }
        return super.mouseClicked(mx,my,button);
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        if(button==0 && pressed) {
            pressed=false;
            held=-1;
            return true;
        }
        return super.mouseReleased(x,y,button);
    }
    @Override protected void containerTick() {
        super.containerTick();
        if(!minecraft.isWindowActive() || held!=menu.pulseButton() || menu.value(0)!=1
                || !menu.getCarried().isEmpty()) held=-1;
        if(held>=3) send(held);
    }
    private static String tr(String key,Object... args) {
        return Component.translatable("desk.tsuresearch."+key,args).getString();
    }
    private void line(GuiGraphics g,String text,int x,int y,int max,int color) {
        if(font.width(text)>max) text=font.plainSubstrByWidth(text,max-9)+"…";
        g.drawString(font,text,leftPos+x,topPos+y,color,false);
    }
    private void bar(GuiGraphics g,int x,int y,int w,int h,int color) {
        g.fill(leftPos+x,topPos+y,leftPos+x+w,topPos+y+h,color);
    }
    private void button(GuiGraphics g,String label,int x,int y,int w,int h,int color) {
        bar(g,x,y,w,h,color);
        line(g,label,x+Math.max(3,(w-font.width(label))/2),y+(h-8)/2,w-6,TEXT);
    }
    static String field(int index) {
        return index<=0 || index>Rules.FIELDS.size() ? "—"
            : Component.translatable("field."+Rules.FIELDS.get(index-1).toLanguageKey()).getString();
    }
    private static String decimal(int tenths) {
        return Integer.toString(tenths/10)+(tenths%10==0?"":"."+tenths%10);
    }
    private String waitReason() {
        return switch(menu.value(60)) {
            case 1 -> tr(menu.value(63)!=0?"done_desk":"need_desk");
            case 2 -> tr(menu.value(63)!=0?"done_rc":"need_rc",field(menu.value(68)));
            case 3 -> tr("need_other");
            case 4 -> tr("lab_level",menu.value(61));
            default -> tr("idle");
        };
    }
    private void machine(GuiGraphics g) {
        int code=menu.value(23);
        if(code<1 || code>WorkResult.State.values().length) return;
        var state=WorkResult.State.values()[code-1];
        String key=menu.value(66)!=0 ? "mixed" : state.name().toLowerCase(Locale.ROOT);
        if(state==WorkResult.State.IDLE) {
            if(menu.value(30)!=0) key="legacy";
            else if(menu.value(29)!=0) key="owner";
            else if(menu.value(0)==2) key="missing";
        }
        String text=key.equals("idle") && menu.value(60)!=0 ? waitReason()
            : Component.translatable("machine.tsuresearch."+key).getString();
        int n=menu.value(65);
        if(n>0) {
            String factor=String.format(Locale.ROOT,"%.2f",Math.sqrt(n));
            line(g,field(menu.value(64))+" · "+n+"/8"+(menu.value(69)==0 || menu.value(69)==2?"  ·  ×"+factor:""),12,149,190,OK);
            line(g,decimal(menu.value(67))+" SU",208,149,84,TEXT);
        }
        String speed=decimal(menu.value(24));
        bar(g,10,169,284,46,0xff293c49);
        line(g,text,15,175,273,state==WorkResult.State.RUNNING?OK:WARN);
        line(g,Component.translatable("machine.tsuresearch.speed",speed).getString(),15,188,100,TEXT);
        if(menu.value(28)!=0) line(g,menu.value(25)+" "+menu.value(26)+" "+menu.value(27),112,188,176,TEXT);
        line(g,tr("port"),15,201,272,DIM);
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {}
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        if(!inside(mx-leftPos,my-topPos)) held=-1;
        tip=ItemStack.EMPTY;
        super.render(g,mx,my,partial);
        if(!tip.isEmpty() && menu.getCarried().isEmpty()) g.renderTooltip(font,tip,mx,my);
        else renderTooltip(g,mx,my);
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        bar(g,0,0,imageWidth,imageHeight,0xff152735);
        bar(g,0,0,imageWidth,2,OK);
        line(g,title.getString(),10,13,135,TEXT);
        button(g,Component.translatable("tree.tsuresearch.back").getString(),148,7,94,21,0xff20574f);
        var active=menu.activeName();
        int state=menu.value(0);
        String name=menu.value(31)<0 ? Component.translatable("tree.tsuresearch.foreign").getString()
            : active==null ? tr("empty") : Component.translatableWithFallback("technology."+active.toLanguageKey(),active.toString()).getString();
        int span=menu.monitor || state==0?284:118;
        line(g,name,10,34,span,OK);
        if(state!=0) {
            line(g,tr(menu.monitor?"cycles":"short_cycles",menu.value(1),menu.value(2)),10,46,span,TEXT);
            bar(g,10,59,284,4,0xff08161d);
            bar(g,10,59,(int)(284L*menu.value(3)/Math.max(1,menu.value(4))),4,OK);
            if(menu.value(69)>0) {
                int shown=menu.value(73);
                String stage=Component.translatable("tree.tsuresearch.stage"+menu.value(69)).getString();
                String current=stage+" "+menu.value(3)+"/"+menu.value(4)+" · "+
                    tr(menu.value(72)==1?"fixed":"preview")+" #"+menu.value(70);
                line(g,current,10,67,182,OK);
                String option=shown==0?(menu.value(71)>1?tr("or",menu.value(71)):tr("prep",menu.value(75)))
                    :("#"+shown+" · "+tr("prep",menu.value(75)));
                if(menu.value(74)==0) option=tr("locked",shown==0?menu.value(70):shown);
                line(g,option+" ›",194,67,100,menu.value(74)==0?WARN:TEXT);
            } else line(g,tr(menu.monitor?"ports":"bag")+(menu.value(61)!=0?" …":""),10,67,284,DIM);
            for(int i=0;i<menu.value(62) && i<9;i++) {
                int x=10+i%3*96,y=78+i/3*21;
                var stack=new ItemStack(Item.byId(menu.value(5+2*i)));
                int have=menu.value(32+3*i),per=menu.value(6+2*i);
                long need=menu.needed(i);
                bar(g,x,y,92,20,0xff0f1f29);
                bar(g,x,y,20,20,have>=need?0xff20574f:0xff783939);
                g.renderItem(stack,leftPos+x+2,topPos+y+2);
                line(g,have+" / "+need,x+23,y+1,67,have>=need?OK:BAD);
                line(g,per==0?tr("later"):tr("unit",per),x+23,y+11,67,DIM);
                if(mx>=leftPos+x && mx<leftPos+x+92 && my>=topPos+y && my<topPos+y+20) tip=stack;
            }
        } else if(!menu.monitor || menu.value(60)!=0) line(g,waitReason(),10,49,284,DIM);
        if(menu.monitor) { machine(g); return; }
        if(state!=0) {
            String key=menu.value(73)>0?"browsing":state==2?"missing":held>=3?"working":"hold";
            button(g,tr(key),132,33,162,23,state==1?(held>=3?0xff167065:0xff21544e):0xff38414d);
        }
        // Keep the strip above the inventory clear on the right for IPN controls.
        if(menu.value(59)!=0) button(g,tr("take"),10,141,188,15,0xff795031);
        else line(g,tr("debit"),10,145,188,DIM);
        for(var slot:menu.slots) {
            bar(g,slot.x-1,slot.y-1,18,18,0xff39515d);
            bar(g,slot.x,slot.y,16,16,0xff0f1f29);
        }
    }
}
