package su.tactics.research;

import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

final class TreeMenu extends AbstractContainerMenu {
    static final int MAX_BYTES=512*1024;
    final TreeModel model;
    interface Source {
        boolean stillValid(Player p);
        net.minecraft.world.level.Level getLevel();
        Component getDisplayName();
        boolean manual();
        void reopen(ServerPlayer viewer);
    }
    final boolean monitor,terminal,remote;
    private final ServerPlayer viewer;
    private final Source lab;
    private final UUID owner;
    private final Rules.Index rules;
    // -1 unlocked, 0 not queued, positive = FIFO rank. Paid counts are split into shorts.
    private final SimpleContainerData data;

    static void open(ServerPlayer player,Source lab) {
        UUID owner=Ownership.player(player);
        if(!lab.stillValid(player)) return;
        if(owner==null) { lab.reopen(player); return; }
        var rules=Rules.snapshot();
        var model=TreeModel.build(rules,Progress.get(player.serverLevel()).queue(owner));
        var b=new FriendlyByteBuf(Unpooled.buffer());
        byte[] bytes;
        try {
            model.write(b);
            // The vanilla data packet encodes both slot index and value as signed shorts.
            if(b.readableBytes()>MAX_BYTES || model.nodes.size()+2L*model.counters>Short.MAX_VALUE) {
                player.displayClientMessage(Component.translatable("tree.tsuresearch.large"),false);
                lab.reopen(player);
                return;
            }
            bytes=new byte[b.readableBytes()];
            b.readBytes(bytes);
        } finally { b.release(); }
        boolean monitor=!lab.manual();
        var provider=new SimpleMenuProvider((id,inv,p)->new TreeMenu(id,monitor,lab instanceof Center,lab instanceof RemoteAccess,model,player,lab,owner,rules),
            lab.getDisplayName());
        player.openMenu(MenuTransition.from(player.containerMenu,provider),buf->{
                buf.writeBoolean(monitor).writeBoolean(lab instanceof Center).writeBoolean(lab instanceof RemoteAccess);
                buf.writeBytes(bytes);
            });
    }

    TreeMenu(int id,boolean monitor,boolean terminal,boolean remote,TreeModel model,ServerPlayer viewer,Source lab,UUID owner,Rules.Index rules) {
        super(DeskMenu.TREE.get(),id);
        this.monitor=monitor;
        this.terminal=terminal;
        this.remote=remote;
        this.model=model;
        this.viewer=viewer;
        this.lab=lab;
        this.owner=owner;
        this.rules=rules;
        data=new SimpleContainerData(model.nodes.size()+model.counters*2);
        addDataSlots(data);
        refresh();
    }
    int rank(int i) { return data.get(i); }
    int paid(TreeModel.Part part) {
        int at=model.nodes.size()+2*part.counter();
        return (data.get(at)&65535) | data.get(at+1)<<16;
    }
    private void refresh() {
        if(viewer==null) return;
        var state=Progress.get(viewer.serverLevel());
        for(int i=0;i<model.nodes.size();i++) {
            var n=model.nodes.get(i);
            boolean done=state.has(owner,n.id());
            data.set(i,done?-1:0);
            for(int j=0;j<n.parts().size();j++) {
                var part=n.parts().get(j);
                int count=done ? part.cycles() : state.completed(owner,n.id(),rules.techs().get(n.id()).parts().get(j));
                int at=model.nodes.size()+2*part.counter();
                data.set(at,count&65535);
                data.set(at+1,count>>>16);
            }
        }
        int rank=0;
        for(var id:state.queue(owner)) {
            int index=model.index(id);
            if(index>=0) data.set(index,++rank);
        }
    }

    @Override public boolean stillValid(Player p) {
        return viewer==null || p==viewer && lab.stillValid(p) && lab.getLevel()==p.level()
            && rules==Rules.snapshot() && owner.equals(Ownership.player(viewer));
    }
    @Override public void broadcastChanges() {
        if(viewer!=null && !stillValid(viewer)) return;
        refresh();
        super.broadcastChanges();
    }
    @Override public ItemStack quickMoveStack(Player p,int slot) { return ItemStack.EMPTY; }
    @Override public boolean clickMenuButton(Player p,int action) {
        if(viewer==null || p.containerMenu!=this || p.isSpectator() || !stillValid(p)) return false;
        if(action==0) {
            lab.reopen(viewer);
            return true;
        }
        if(!model.change(Progress.get(viewer.serverLevel()),owner,action)) return false;
        broadcastChanges();
        return true;
    }
}
