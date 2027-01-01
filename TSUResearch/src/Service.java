package su.tactics.research;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import su.tactics.engineering.api.*;
import su.tactics.research.Laboratory.Mechanical;
import su.tactics.research.Links.Node;

/** A paid cohort lasts at most one server tick. Never saved or created by a UI query. */
final class Service {
    enum State { IDLE, ACTIVE, NO_POWER, FULL, NO_LINK, NO_TEAM }
    private long tick=Long.MIN_VALUE;
    private UUID team;
    private Map<Node,ResourceLocation> cohort=Map.of();
    State state=State.IDLE;
    int percent;

    static int bonus(Collection<ResourceLocation> fields) { return 5*new HashSet<>(fields).size(); }

    void update(ServerLevel level,Center center,int capacity) {
        if(tick==level.getGameTime()) return;
        tick=level.getGameTime();
        percent=0;
        state=State.IDLE;
        cohort=Map.of();
        team=Ownership.machine(center,center.placer);
        if(team==null) { state=State.NO_TEAM; return; }
        var progress=Progress.get(level);
        var links=progress.links.members(Node.of(center));
        if(links.size()>capacity) { state=State.FULL; return; }
        if(progress.active(team)==null) return;
        state=State.NO_LINK;
        if(links.isEmpty()) return;
        var peers=Links.peers(center);
        var available=new HashMap<Node,ResourceLocation>();
        for(var link:links) {
            if(!team.equals(link.team()) || !peers.contains(link.lab().pos())) continue;
            if(link.lab().resolve(level) instanceof Mechanical m && team.equals(Ownership.machine(m,m.placer))) {
                var field=Laboratory.field(Engineering.modules(m));
                if(field!=null) available.put(link.lab(),field);
            }
        }
        if(available.isEmpty()) return;
        state=State.NO_POWER;
        if(Engineering.pay(center,Center.COST)!=PowerPayment.PAID) return;
        cohort=Map.copyOf(available);
        percent=bonus(cohort.values());
        state=State.ACTIVE;
    }

    static int earned(ServerLevel level,Mechanical machine,UUID owner,ResourceLocation field) {
        var links=Progress.get(level).links;
        var lab=Node.of(machine);
        var link=links.get(lab);
        if(link==null || !link.team().equals(owner) || !(link.center().resolve(level) instanceof Center c)
            || !owner.equals(Ownership.machine(c,c.placer)) || !owner.equals(Ownership.machine(machine,machine.placer))) return 0;
        int capacity=c.capacity(level);
        if(capacity==0 || links.members(link.center()).size()>capacity) return 0;
        var service=c.service;
        service.update(level,c,capacity);
        if(!owner.equals(service.team) || !field.equals(service.cohort.get(lab)) || links.get(lab)!=link
            || !Links.peers(c).contains(lab.pos())) return 0;
        // Replay checks the same live inlet, not its remaining charge. Swapping it denies the grant.
        return Engineering.pay(c,Center.COST)==PowerPayment.PAID ? service.percent : 0;
    }
}
