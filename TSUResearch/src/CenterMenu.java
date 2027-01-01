package su.tactics.research;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import su.tactics.engineering.api.*;
import su.tactics.research.Links.Node;
import su.tactics.research.Laboratory.Mechanical;

/** Page navigation opens a new container id. A delayed click cannot select a different BE. */
final class CenterMenu extends AbstractContainerMenu {
    static final int ROWS=6, HEADER=10, STRIDE=7;
    static final int PREV=1,NEXT=2,REFRESH=3,TREE=4,ADD=10,DROP=20;
    private final SimpleContainerData data=new SimpleContainerData(2*(HEADER+ROWS*STRIDE));
    private final ServerPlayer viewer;
    private final Center center;
    private final UUID team;
    private final List<Node> rows;
    private final int page;

    static void open(ServerPlayer p,Center c,int requested) {
        var owner=Ownership.player(p);
        if(!Links.authorized(p,c,owner)) return;
        var level=p.serverLevel();
        var links=Progress.get(level).links;
        var nodes=new LinkedHashSet<Node>();
        for(var link:links.members(Node.of(c))) nodes.add(link.lab());
        for(var pos:Links.peers(c)) {
            if(Links.loaded(level,pos) instanceof Mechanical m && owner.equals(Ownership.machine(m,m.placer)))
                nodes.add(Node.of(m));
        }
        int pages=Math.max(1,(nodes.size()+ROWS-1)/ROWS);
        int page=Math.clamp(requested,0,pages-1);
        var rows=nodes.stream().skip(page*ROWS).limit(ROWS).toList();
        var provider=new SimpleMenuProvider((id,inv,user)->new CenterMenu(id,p,c,owner,rows,page,pages),c.getDisplayName());
        p.openMenu(MenuTransition.from(p.containerMenu,provider));
    }
    CenterMenu(int id,ServerPlayer p,Center c,UUID owner,List<Node> rows,int page,int pages) {
        super(DeskMenu.CENTER.get(),id);
        viewer=p; center=c; team=owner; this.rows=rows; this.page=page;
        addDataSlots(data);
        put(0,page); put(1,pages); put(2,rows.size());
        for(int i=0;i<rows.size();i++) {
            var pos=rows.get(i).pos();
            int k=HEADER+i*STRIDE;
            put(k,pos.getX()); put(k+1,pos.getY()); put(k+2,pos.getZ());
        }
        if(p!=null) refresh();
    }
    private void put(int k,int value) { data.set(2*k,value&65535); data.set(2*k+1,value>>>16); }
    int value(int k) { return (data.get(2*k)&65535)|(data.get(2*k+1)<<16); }
    private void refresh() {
        var level=viewer.serverLevel();
        var links=Progress.get(level).links;
        var anchor=Node.of(center);
        var power=Engineering.power(center);
        var network=Engineering.network(center);
        int capacity=center.capacity(level);
        put(3,links.members(anchor).size()); put(4,capacity);
        put(5,power.storedFE()); put(6,power.capacityFE());
        put(7,capacity==0 ? 0 : center.service.percent);
        put(8,capacity==0 ? -1 : center.service.state.ordinal());
        put(9,network.state().ordinal());
        for(int i=0;i<rows.size();i++) {
            var node=rows.get(i);
            var link=links.get(node);
            boolean ours=link!=null && anchor.equals(link.center());
            int k=HEADER+i*STRIDE;
            put(k+3,ours ? 1 : link==null ? 0 : 2);
            put(k+4,0); put(k+5,0); put(k+6,0);
            if(!network.peers().contains(node.pos()) || !(node.resolve(level) instanceof Mechanical m)) continue;
            if(!team.equals(Ownership.machine(m,m.placer)) || ours && !team.equals(link.team())) {
                put(k+6,-1); continue;
            }
            var modules=Engineering.modules(m);
            var field=Laboratory.field(modules);
            if(field==null) continue;
            put(k+4,Rules.FIELDS.indexOf(field)+1); put(k+5,modules.count()); put(k+6,m.last.state().ordinal()+1);
        }
    }
    @Override public boolean stillValid(Player p) {
        return viewer==null || viewer==p && Links.authorized(viewer,center,team);
    }
    @Override public void broadcastChanges() {
        if(viewer!=null && !stillValid(viewer)) return;
        if(viewer!=null && viewer.tickCount%5==0) refresh();
        super.broadcastChanges();
    }
    @Override public ItemStack quickMoveStack(Player p,int slot) { return ItemStack.EMPTY; }
    @Override public boolean clickMenuButton(Player p,int action) {
        if(viewer==null || p.containerMenu!=this || !stillValid(p) || !getCarried().isEmpty()) return false;
        if(action==TREE) { TreeMenu.open(viewer,center); return true; }
        if(action==NEXT || action==PREV || action==REFRESH) {
            open(viewer,center,page+(action==NEXT?1:action==PREV?-1:0)); return true;
        }
        boolean attach=action<DROP;
        int index=action-(attach?ADD:DROP);
        if(index<0 || index>=rows.size()) return false;
        if(!Progress.get(viewer.serverLevel()).links.change(viewer,center,team,rows.get(index),attach))
            viewer.displayClientMessage(Center.message("denied"),true);
        open(viewer,center,page); return true;
    }
}
