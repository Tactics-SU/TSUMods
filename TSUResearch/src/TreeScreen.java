package su.tactics.research;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

// Not a container screen: neither inventory slots nor sorting widgets belong over the graph.
final class TreeScreen extends Screen implements MenuAccess<TreeMenu> {
    private static final int INK=0xffecf6f7, DIM=0xffa4bac8, MINT=0xff61e6c6, GOLD=0xffffc36c;
    private static final int PITCH=106, STEP=52, TOP=36;
    private final TreeMenu menu;
    private final TreeModel model;
    private int selected=-1, scrollX, scrollY, detail, detailMax, queueOffset;
    private boolean drag;
    private final Clicks clicks=new Clicks();

    // Pair completed clicks on the same action, never on a card that changed queue state.
    static final class Clicks {
        private int down, previous;
        private long last;
        void cancel() { down=previous=0; }
        void press(int action) {
            if(action==0) cancel();
            down=action;
        }
        int release(int action,long now) {
            if(down==0 || action!=down) { cancel(); return 0; }
            down=0;
            if(previous==action && now-last<250) { cancel(); return action; }
            previous=action;
            last=now;
            return 0;
        }
    }
    private ItemStack tooltip;
    private final List<Integer> queue=new ArrayList<>();

    TreeScreen(TreeMenu menu,Inventory inv,Component title) {
        super(title);
        this.menu=menu;
        model=menu.model;
    }
    @Override public TreeMenu getMenu() { return menu; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.player.closeContainer(); }
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if(minecraft.options.keyInventory.matches(key,scan)) { onClose(); return true; }
        return super.keyPressed(key,scan,mods);
    }
    private static String tr(String key,Object... args) {
        return Component.translatable("tree.tsuresearch."+key,args).getString();
    }
    private static String label(String type,ResourceLocation id) {
        return Component.translatableWithFallback(type+"."+id.toLanguageKey(),id.toString()).getString();
    }
    private String name(int i) { return label("technology",model.nodes.get(i).id()); }
    private int split() { return width-Math.clamp(width/3,136,208); }
    private int bottom() { return height-46; }
    private int px(TreeModel.Node n) { return 16+n.column()*PITCH-scrollX; }
    private int py(TreeModel.Node n) { return TOP+11+n.row()*STEP-scrollY; }
    private void clampView() {
        scrollX=Math.clamp(scrollX,0,Math.max(0,model.columns*PITCH+18-split()));
        scrollY=Math.clamp(scrollY,0,Math.max(0,model.height*STEP+TOP+10-bottom()));
        detail=Math.clamp(detail,0,detailMax);
        queueOffset=Math.clamp(queueOffset,0,Math.max(0,queue.size()*PITCH+20-width));
    }
    private void select(int i,boolean focus) {
        selected=i;
        detail=0;
        if(focus) {
            var n=model.nodes.get(i);
            scrollX=n.column()*PITCH-(split()-PITCH)/2;
            scrollY=n.row()*STEP-(bottom()-TOP-STEP)/2;
            clampView();
        }
    }
    private boolean accessible(TreeModel.Node node,int excluded,int before) {
        java.util.function.IntPredicate known=i->i>=0 && i!=excluded && menu.rank(i)!=0 && menu.rank(i)<before;
        return node.parents().stream().allMatch(known::test) && node.parts().stream().allMatch(p->
            p.options().stream().anyMatch(o->o.requires().stream().allMatch(id->known.test(model.index(id)))));
    }
    private boolean canChange(int i) {
        var node=model.nodes.get(i);
        if(menu.rank(i)<0) return false;
        if(menu.rank(i)>0)
            return queue.stream().noneMatch(q->menu.rank(q)>menu.rank(i)
                && accessible(model.nodes.get(q),-1,menu.rank(q)) && !accessible(model.nodes.get(q),i,menu.rank(q)));
        return !node.parts().isEmpty() && accessible(node,-1,Integer.MAX_VALUE);
    }
    private String status(int i) {
        int rank=menu.rank(i);
        if(rank<0) return tr("done");
        if(rank>0) return tr("queued",rank);
        if(model.nodes.get(i).parts().isEmpty()) return tr("external");
        return tr(canChange(i)?"available":"locked");
    }
    private int color(int i) {
        int rank=menu.rank(i);
        return rank<0?MINT:rank>0?GOLD:canChange(i)?INK:DIM;
    }
    private void print(GuiGraphics g,String text,int x,int y,int max,int color) {
        if(font.width(text)>max) text=font.plainSubstrByWidth(text,Math.max(0,max-9))+"…";
        g.drawString(font,text,x,y,color,false);
    }
    private void node(GuiGraphics g,int i) {
        var n=model.nodes.get(i);
        int x=px(n),y=py(n),color=color(i);
        if(x+90<8||x>=split()||y+38<TOP||y>=bottom()) return;
        g.fill(x,y,x+90,y+38,selected==i?MINT:0xff395161);
        g.fill(x+1,y+1,x+89,y+37,selected==i?0xff1d4348:0xff182d3b);
        print(g,name(i),x+6,y+6,79,INK);
        print(g,status(i),x+6,y+19,79,color);
        long total=0,paid=0;
        for(var p:n.parts()) { total+=p.cycles(); paid+=menu.paid(p); }
        g.fill(x+5,y+32,x+85,y+34,0xff0a171e);
        if(total>0) g.fill(x+5,y+32,x+5+(int)(80*paid/total),y+34,color);
    }

    private void graph(GuiGraphics g) {
        g.enableScissor(8,TOP,split()-4,bottom());
        for(int i=0;i<model.nodes.size();i++) {
            var n=model.nodes.get(i);
            for(int parent:n.parents()) {
                var a=model.nodes.get(parent);
                int x=px(a)+90,y=py(a)+19,u=px(n),v=py(n)+19;
                int color=selected==i||selected==parent ? MINT:0xff4b6577;
                g.hLine(x,x+7,y,color);
                if(n.column()==a.column()+1) {
                    if(y!=v) g.vLine(x+7,Math.min(y,v),Math.max(y,v),color);
                    g.hLine(x+7,u,v,color);
                } else {
                    // Route long prerequisites in the free lane above the cards.
                    int lane=py(n)-6;
                    g.vLine(x+7,Math.min(y,lane),Math.max(y,lane),color);
                    g.hLine(x+7,u-6,lane,color);
                    g.vLine(u-6,lane,v,color);
                    g.hLine(u-6,u,v,color);
                }
                g.fill(u-3,v-2,u,v+3,color);
            }
        }
        for(int i=0;i<model.nodes.size();i++) node(g,i);
        g.disableScissor();
    }
    private void details(GuiGraphics g,int mx,int my) {
        if(selected<0) return;
        var n=model.nodes.get(selected);
        int x=split()+9,w=width-x-14,y=TOP+8-detail;
        g.enableScissor(split(),TOP,width-8,bottom()-26);
        for(var line:font.split(Component.literal(name(selected)),w)) {
            g.drawString(font,line,x,y,INK,false); y+=11;
        }
        print(g,status(selected),x,y,w,color(selected)); y+=16;
        if(n.labLevel()>0) {
            for(var line:font.split(Component.translatable("tree.tsuresearch.lab_level",n.labLevel()),w)) {
                g.drawString(font,line,x,y,GOLD,false); y+=11;
            }
            y+=2;
        }
        if(!n.parents().isEmpty()) {
            print(g,tr("needs"),x,y,w,DIM); y+=12;
            for(var p:n.parents()) {
                print(g,"› "+name(p),x,y,w,menu.rank(p)==0?GOLD:MINT); y+=11;
            }
            y+=5;
        }
        for(var part:n.parts()) {
            g.fill(x,y,x+w,y+1,0xff375362); y+=6;
            int left=part.cycles()-menu.paid(part);
            boolean supported=n.labLevel()<=Rules.RC1.get(Rules.LAB_LEVEL) && Rules.supported(part.field(),part.limits());
            print(g,(left==0?"✔ ":"")+label("field",part.field()),x,y,w,left==0?MINT:INK); y+=11;
            String place=part.manual()?(supported?"either":"manual"):(supported?"rc":"auto");
            print(g,tr(left==0?"done":place),x,y,w,left==0?MINT:GOLD); y+=11;
            print(g,tr("cycles",menu.paid(part),part.cycles()),x,y,w,INK); y+=11;
            if(left==0) { y+=5; continue; }
            if(part.processing()==0) {
                print(g,tr("cost",part.experiment()),x,y,w,DIM); y+=11;
                print(g,tr("remaining"),x,y,w,INK); y+=11;
            }
            for(var e:part.limits().entrySet()) {
                print(g,label("limit",e.getKey())+" ≥ "+e.getValue(),x,y,w,GOLD); y+=11;
            }
            int number=0;
            for(var choice:part.options()) {
                if(part.processing()!=0) {
                    if(number>0) { print(g,tr("or"),x,y,w,GOLD); y+=11; }
                    print(g,"#"+(++number)+" "+choice.id().getPath(),x,y,w,INK); y+=11;
                    for(var dep:choice.requires()) {
                        int index=model.index(dep);
                        boolean open=index>=0 && menu.rank(index)<0;
                        print(g,(open?"✔ ":"✘ ")+label("technology",dep),x,y,w,open?MINT:GOLD); y+=11;
                    }
                    int i=0;
                    for(int work:new int[]{choice.preparation(),part.experiment(),part.processing()}) {
                        print(g,tr("stage"+(++i))+": "+work,x,y,w,DIM); y+=11;
                    }
                    print(g,tr("per_cycle"),x,y,w,INK); y+=11;
                }
                int dx=x;
                for(var pack:choice.packs()) {
                    String amount=Long.toString((long)pack.count()*(part.processing()==0?left:1));
                    int span=22+font.width(amount)+6;
                    if(dx+span>x+w) { dx=x; y+=20; }
                    var item=new ItemStack(Item.byId(pack.item()));
                    g.renderItem(item,dx,y);
                    g.drawString(font,amount,dx+18,y+4,INK,false);
                    if(mx>=dx && mx<dx+17 && my>=y && my<y+17 && my>=TOP && my<bottom()-26)
                        tooltip=item;
                    dx+=span;
                }
                y+=25;
            }
        }
        g.disableScissor();
        detailMax=Math.max(0,y+detail-bottom()+29);
        if(detailMax>0) {
            int track=bottom()-TOP-27;
            int pos=TOP+(track-12)*detail/detailMax;
            g.fill(width-11,pos,width-9,pos+12,MINT);
        }
        boolean enabled=canChange(selected);
        boolean queued=menu.rank(selected)>0;
        g.fill(x-2,bottom()-23,x+w,bottom()-4,enabled?0xff216156:0xff293a47);
        String action=enabled?tr(queued?"remove":"add"):queued?tr("dependent"):status(selected);
        print(g,action,x+3,bottom()-17,w-7,enabled?INK:DIM);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        queue.clear();
        for(int i=0;i<model.nodes.size();i++) if(menu.rank(i)>0) queue.add(i);
        queue.sort(Comparator.comparingInt(menu::rank));
        if(selected<0 && !model.nodes.isEmpty()) {
            int first=queue.isEmpty()?0:queue.getFirst();
            if(queue.isEmpty()) for(int i=0;i<model.nodes.size();i++) if(canChange(i)) { first=i; break; }
            select(first,true);
        }
        clampView();
        tooltip=null;
        g.fill(0,0,width,height,0xf50b161f);
        g.fill(8,7,width-8,30,0xff192f3e);
        g.fill(8,7,split()-4,9,MINT);
        print(g,tr("title"),16,15,split()-26,MINT);
        print(g,tr(menu.remote?"close":menu.terminal?"center":menu.monitor?"machine":"desk")+" ›",split()+8,15,width-split()-20,INK);
        g.fill(8,TOP,split()-4,bottom(),0xff101f2a);
        g.fill(split(),TOP,width-8,bottom(),0xff182c39);
        if(model.nodes.isEmpty()) print(g,tr("none"),16,TOP+10,split()-24,DIM);
        graph(g);
        details(g,mx,my);
        print(g,tr("queue",queue.size()),10,bottom()+5,width/2,INK);
        String hint=tr("hint");
        if(font.width(hint)<width/2) g.drawString(font,hint,width-10-font.width(hint),bottom()+5,DIM,false);
        g.enableScissor(8,height-27,width-8,height-3);
        for(int j=0;j<queue.size();j++) {
            int i=queue.get(j),x=10+j*PITCH-queueOffset;
            g.fill(x,height-26,x+102,height-6,i==selected?0xff235052:0xff203441);
            print(g,(j+1)+". "+name(i),x+4,height-20,94,j==0?GOLD:INK);
        }
        g.disableScissor();
        if(tooltip!=null) g.renderTooltip(font,tooltip,mx,my);
    }
    private void send(int action) { minecraft.gameMode.handleInventoryButtonClick(menu.containerId,action); }
    private int action(int i) {
        return i>=0 && canChange(i) ? i*2+(menu.rank(i)>0?2:1) : 0;
    }
    private int card(double x,double y) {
        if(x<8 || x>=split()-4 || y<TOP || y>=bottom()) return -1;
        for(int i=0;i<model.nodes.size();i++) {
            var n=model.nodes.get(i);
            if(x>=px(n)&&x<px(n)+90 && y>=py(n)&&y<py(n)+38) return i;
        }
        return -1;
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if(button!=0) { clicks.cancel(); return false; }
        int hit=card(x,y);
        clicks.press(action(hit));
        if(x>=split() && x<width-8 && y>=7 && y<30) { send(0); return true; }
        if(y>=height-26 && y<height-6 && x>=10 && x<width-8) {
            int at=(int)x-10+queueOffset;
            if(at/PITCH<queue.size() && at%PITCH<102) select(queue.get(at/PITCH),true);
            return true;
        }
        if(y<TOP || y>=bottom()) return false;
        if(x>=split()+7 && x<width-14 && y>=bottom()-23 && y<bottom()-4 && selected>=0) {
            int action=action(selected);
            if(action!=0) send(action);
            return true;
        }
        if(x<8 || x>=split()-4) return false;
        drag=true;
        if(hit>=0) select(hit,false);
        return true;
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        if(button!=0) return false;
        drag=false;
        int action=clicks.release(action(card(x,y)),net.minecraft.Util.getMillis());
        if(action!=0) send(action);
        return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if(!drag || button!=0) return false;
        if(dx!=0 || dy!=0) clicks.cancel();
        scrollX-=(int)Math.round(dx);
        scrollY-=(int)Math.round(dy);
        clampView();
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical) {
        clicks.cancel();
        int d=(int)Math.round(-vertical*24);
        if(y>=bottom()) queueOffset+=d*2;
        else if(x>=split()) detail+=d;
        else if(hasShiftDown() || model.height*STEP+TOP+10<=bottom()) scrollX+=d;
        else scrollY+=d;
        clampView();
        return true;
    }
}
