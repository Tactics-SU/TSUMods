package su.tactics.research;

import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.player.Player;
import su.tactics.research.Links.Node;

/** A tree source only: never a remote entry to CenterMenu. */
record RemoteAccess(ServerLevel getLevel, Node anchor) implements TreeMenu.Source {
    static String check(Node expected,Node held,String dimension,Node installed,UUID player,UUID owner,boolean formed) {
        if(!expected.equals(held)) return "unbound";
        if(!expected.dimension().equals(dimension)) return "dimension";
        if(installed==null) return "offline";
        if(!expected.equals(installed)) return "replaced";
        if(player==null || !player.equals(owner)) return "denied";
        return formed?null:"incomplete";
    }
    String problem(ServerPlayer p) {
        if(p.isSpectator()) return "denied";
        if(p.level()!=getLevel || !anchor.dimension().equals(getLevel.dimension().location().toString())) return "dimension";
        var held=Remote.find(p,anchor);
        if(held==null) return "unbound";
        if(!(Links.loaded(getLevel,anchor.pos()) instanceof Center c) || c.isRemoved()) return "offline";
        return check(anchor,held,getLevel.dimension().location().toString(),Node.of(c),Ownership.player(p),
            Ownership.machine(c,c.placer),c.capacity(getLevel)>0);
    }
    public boolean stillValid(Player p) { return p instanceof ServerPlayer server && problem(server)==null; }
    public Component getDisplayName() { return Component.translatable("item.tsuresearch.remote"); }
    public boolean manual() { return false; }
    public void reopen(ServerPlayer viewer) {
        if(viewer.containerMenu instanceof TreeMenu) viewer.closeContainer();
    }
}
