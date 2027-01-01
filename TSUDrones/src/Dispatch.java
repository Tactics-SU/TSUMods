package su.tactics.drones;

import java.util.*;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import su.tactics.drones.Orders.*;
import su.tactics.drones.api.DroneOrders.Cell;
import static su.tactics.drones.TSUDrones.*;

final class Dispatch {
    private static final Reservations<GlobalPos> locks=new Reservations<>();
    private static final Map<UUID,Fleet> fleets=new HashMap<>();

    private static final class Flight {
        final Job job;
        final int cell, slot, drone;
        final Station dock;
        final Reservations<GlobalPos>.Claim claim;
        Vec3 pos;
        boolean home;
        Flight(Job job,int index,int slot,int drone,Station dock,Reservations<GlobalPos>.Claim claim,Vec3 start) {
            this.job=job; this.cell=index; this.slot=slot; this.drone=drone;
            this.dock=dock; this.claim=claim; pos=start;
        }
        void recall() { claim.release(); home=true; }
        boolean move(Vec3 to) {
            double step=SPEED.get()/20.0;
            Vec3 delta=to.subtract(pos);
            if (delta.lengthSqr()<=step*step) { pos=to; return true; }
            pos=pos.add(delta.normalize().scale(step));
            return false;
        }
    }
    private static final class Fleet {
        final List<Flight> flights=new ArrayList<>();
        String reason="Нет заказов";
        boolean visible;
        final Map<Integer,Integer> cursors=new HashMap<>();
        final Map<GlobalPos,Integer> retryAfter=new HashMap<>();
        String lastRefusal="";
        int rotate;
        void stop() { flights.forEach(Flight::recall); flights.clear(); }
    }
    static void recall(Job j) {
        for (Fleet fleet:fleets.values()) for (Flight f:fleet.flights) if (f.job==j) f.recall();
    }
    static void forget(UUID id) {
        Fleet fleet=fleets.remove(id);
        if (fleet!=null) fleet.stop();
    }
    static void clear() { fleets.values().forEach(Fleet::stop); fleets.clear(); }
    static boolean busy(UUID id) { return fleets.containsKey(id) && !fleets.get(id).flights.isEmpty(); }
    static String status(UUID id) {
        var fleet=fleets.get(id);
        return fleet==null ? "Нет рейсов" : fleet.reason+" · в полёте: "+fleet.flights.size();
    }
    private static boolean willing(ServerPlayer p,Job j) {
        return j.owner.equals(p.getUUID()) || j.team.equals(Controls.assisting.get(p.getUUID()));
    }
    private static boolean near(ServerPlayer p,Cell c) {
        double range=RANGE.get();
        return p.position().distanceToSqr(c.pos().getCenter())<=range*range;
    }
    private static Vec3 origin(ServerPlayer p) { return p.position().add(0,1.3,0); }

    static void tick(MinecraftServer server) {
        Orders data=Orders.get(server.overworld());
        for (ServerPlayer p:server.getPlayerList().getPlayers()) tickPlayer(p,data,server.getTickCount());
    }
    static void tickPlayer(ServerPlayer p,Orders data,int tick) {
        UUID id=p.getUUID();
        Fleet fleet=fleets.computeIfAbsent(id,key->new Fleet());
        UUID team=Orders.team(p);
        if (!Objects.equals(team,Controls.assisting.get(id))) Controls.assisting.remove(id);
        Station dock=Station.worn(p);
        if (team==null || !p.isAlive() || p.isSpectator()) {
            fleet.stop(); fleet.reason="Ожидание игрока или команды";
            return;
        }
        var level=p.serverLevel();
        var busy=new BitSet();
        for (var it=fleet.flights.iterator();it.hasNext();) {
            Flight f=it.next();
            Job j=f.job;
            if (!f.dock.same(dock) || j.dimension!=level.dimension()) {
                f.recall(); it.remove(); continue;
            }
            Cell c=j.cells.get(f.cell);
            if (!j.team.equals(team) || !willing(p,j) || j.phase!=Phase.ACTIVE || !near(p,c)
                || !Building.loaded(level,c.pos())) f.recall();
            if (f.home) {
                if (f.move(origin(p))) { it.remove(); continue; }
            } else if (f.move(c.pos().getCenter().add(0,.65,0))) {
                String refusal=Building.place(p,c,f.slot);
                if (refusal==null) data.mark(j,f.cell,level.getBlockState(c.pos())==c.state());
                else {
                    fleet.lastRefusal=refusal;
                    fleet.retryAfter.put(GlobalPos.of(j.dimension,c.pos()),tick+100);
                }
                f.recall();
            }
            busy.set(f.drone);
        }
        if (dock!=null) dock.charge(busy);
        if (tick%4!=0) return;

        List<Job> jobs=new ArrayList<>();
        for (Job j:data.jobs.values())
            if (j.team.equals(team) && j.dimension==level.dimension() && j.open()) jobs.add(j);
        fleet.cursors.keySet().removeIf(jobId->!jobs.contains(data.jobs.get(jobId)));
        fleet.retryAfter.values().removeIf(until->until<=tick);
        if (!jobs.isEmpty()) Collections.rotate(jobs,fleet.rotate++%jobs.size());
        var ghosts=new ArrayList<Cell>();
        var paths=new ArrayList<Scene.Craft>();
        fleet.reason="Нет активных заказов";
        int[] batteries=dock==null ? new int[0] : dock.batteries();
        for (Job j:jobs) {
            boolean active=j.phase==Phase.ACTIVE && willing(p,j);
            int budget=Math.min(128,j.cells.size());
            // Observers and helpers must not advance another pilot's window.
            int start=fleet.cursors.getOrDefault(j.id,0);
            fleet.cursors.put(j.id,(start+budget)%j.cells.size());
            for (int k=0;k<budget && j.open();k++) {
                int i=(start+k)%j.cells.size();
                Cell c=j.cells.get(i);
                if (!near(p,c)) { fleet.reason="Вне радиуса"; continue; }
                if (!Building.loaded(level,c.pos())) { fleet.reason="Чанк выгружен"; continue; }
                var existing=level.getBlockState(c.pos());
                data.mark(j,i,existing==c.state());
                if (j.done.get(i)) continue;
                if (!active) { fleet.reason=j.phase==Phase.PAUSED ? "Пауза" : "Помощь выключена"; continue; }
                if (!existing.isAir()) { fleet.reason="Препятствие "+c.pos().toShortString(); continue; }
                if (dock==null || batteries.length==0) { fleet.reason="Нет станции или дронов"; continue; }
                GlobalPos target=GlobalPos.of(j.dimension,c.pos());
                if (locks.taken(target)) continue;
                if (fleet.retryAfter.containsKey(target)) { fleet.reason=fleet.lastRefusal; continue; }
                int drone=0;
                while (drone<Math.min(batteries.length,LIMIT.get()) &&
                    (busy.get(drone) || batteries[drone]<COST.get())) drone++;
                if (drone>=Math.min(batteries.length,LIMIT.get())) {
                    if (busy.isEmpty()) fleet.reason="Нужна зарядка";
                    continue;
                }
                if (!Building.allowed(p,c.pos())) { fleet.reason="Нет прав"; continue; }
                fleet.reason="Нужен "+c.state().getBlock().getName().getString();
                for (int s=0;s<p.getInventory().items.size();s++) {
                    var stack=p.getInventory().items.get(s);
                    if (!Building.plain(stack,c.state().getBlock().asItem())) continue;
                    var claim=locks.tryClaim(target,id,s,stack.getCount());
                    if (claim==null) continue;
                    if (!dock.launch(drone)) { claim.release(); break; }
                    fleet.flights.add(new Flight(j,i,s,drone,dock,claim,origin(p)));
                    busy.set(drone);
                    fleet.reason="Строим";
                    break;
                }
            }
        }
        if (!fleet.flights.isEmpty()) fleet.reason="Рейсы";
        // Keep a stable preview rather than blinking through the work scheduler's rotating windows.
        for (Job j:jobs) if (j.open()) {
            for (int i=j.done.nextClearBit(0);i<j.cells.size() && ghosts.size()<256;i=j.done.nextClearBit(i+1)) {
                Cell c=j.cells.get(i);
                if (near(p,c) && level.hasChunkAt(c.pos())) ghosts.add(c);
            }
        }
        for (Flight f:fleet.flights) paths.add(new Scene.Craft(f.drone,f.pos,f.home ? null : f.job.cells.get(f.cell).state()));
        boolean visible=!jobs.isEmpty() || !paths.isEmpty();
        if (visible || fleet.visible) {
            PacketDistributor.sendToPlayer(p,new Scene(level.dimension().location(),ghosts,paths));
            if (tick%20==0 && !jobs.isEmpty())
                p.displayClientMessage(Component.literal(jobs.getFirst().status()+" · "+status(id)),true);
        }
        fleet.visible=visible;
    }
}
