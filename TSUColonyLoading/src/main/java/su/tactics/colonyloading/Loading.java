package su.tactics.colonyloading;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.core.colony.Colony;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerChunkCache;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import static su.tactics.colonyloading.Policy.*;

@Mod("tsucolonyloading")
public final class Loading {
    private static final Logger LOG = LoggerFactory.getLogger("tsucolonyloading");
    private static final AtomicBoolean CHANGED = new AtomicBoolean(true);
    private static Loading current;
    private final Map<Colony,Lease> leases = new IdentityHashMap<>();
    private final Map<Colony,Status> last = new IdentityHashMap<>();
    private final Policy queue = new Policy();
    private long clock;
    private boolean fault;

    public Loading(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, Settings.SPEC);
        modBus.addListener(new Network(this)::register);
        var events = NeoForge.EVENT_BUS;
        events.addListener(this::start);
        events.addListener(this::tick);
        events.addListener(this::stop);
        events.addListener(new Operator(this)::register);
    }

    private void start(ServerStartedEvent event) {
        clock = 0;
        fault = false;
        current = this;
        dirty();
    }

    private void stop(ServerStoppingEvent event) {
        leases.values().forEach(l -> queue.cancel(l, Status.OFF, "server stop"));
        current = null;
        leases.clear();
        last.clear();
    }

    public static void dirty() { CHANGED.set(true); }

    public static boolean active(Colony c) {
        if (current == null) return false;
        Lease l = current.leases.get(c);
        return l != null && l.admitted && l.ready == l.territory.size() && !l.territory.isEmpty()
            && ((RegionTickets) l.backend).entities();
    }

    public static void nativeAdded(Colony c, long pos) {
        if (current == null) return;
        Lease l = current.leases.get(c);
        if (l != null) l.nativeAdded(pos);
    }

    public static boolean beginHandoff(Colony c, ServerChunkCache cache, long pos) {
        if (current == null || current.fault) return false;
        Lease l = current.leases.get(c);
        if (l == null || ((RegionTickets)l.backend).level().getChunkSource() != cache
                || !l.backend.nativeTicket(pos) || !l.beginHandoff(pos)) return false;
        dirty();
        return true;
    }

    // MineColonies keys its region tickets by ChunkPos, not colony ID. A new
    // claimant can reacquire that same key before our turn in the queue.
    static boolean claimedByAnother(Colony source, ServerLevel level, long pos) {
        if (current == null) return false;
        for (Colony c : current.leases.keySet()) {
            if (c != source && c.getWorld() == level && c.getTicketedChunks().contains(pos)) return true;
        }
        return false;
    }

    static Role role(Colony c, UUID player) {
        var perms = c.getPermissions();
        if (player.equals(perms.getOwner())) return Role.OWNER;
        var record = perms.getPlayers().get(player);
        if (record == null || record.getRank() == null) return Role.OTHER;
        int id = record.getRank().getId();
        if (perms.getRankOfficer() != null && id == perms.getRankOfficer().getId()) return Role.OFFICER;
        if (perms.getRankFriend() != null && id == perms.getRankFriend().getId()) return Role.FRIEND;
        return Role.OTHER;
    }

    static CompoundTag options(Colony c) { return ((ColonyData)c).tsucl$get(); }
    Lease lease(Colony c) { return leases.get(c); }
    static boolean enabled(Colony c) {
        return options(c).isEmpty() ? Settings.DEFAULT_ON.get() : options(c).getBoolean("enabled");
    }
    static String rank(Colony c) {
        return options(c).isEmpty() ? Settings.DEFAULT_RANK.get() : options(c).getString("minimumRank");
    }

    void configure(Colony c, boolean on, String rank) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("schemaVersion", 1);
        tag.putString("minimumRank", rank);
        tag.putBoolean("enabled", on);
        ((ColonyData)c).tsucl$set(tag);
        c.markDirty();
        Lease l = leases.get(c);
        if (l != null) {
            l.revision++;
            if (!on) queue.cancel(l, Status.OFF, "manual");
        }
        dirty();
    }

    private void tick(ServerTickEvent.Pre e) {
        if (current != this || fault) return;
        try {
            update(e.getServer());
        } catch (RuntimeException ex) {
            fault = true;
            LOG.error("Stopping colony loading after failure; use reconcile to retry", ex);
            for (var l : leases.values()) {
                try { queue.cancel(l, Status.ERROR, "backend failure"); }
                catch (RuntimeException cleanup) { LOG.error("Failed to release tickets", cleanup); }
            }
        }
    }

    void retry() { fault = false; dirty(); }

    private void update(MinecraftServer server) {
        ++clock;
        boolean refresh = CHANGED.getAndSet(false) || clock % Settings.INTERVAL.get() == 0;
        var manager = IColonyManager.getInstance();
        List<Colony> colonies = new ArrayList<>();
        Set<Colony> live = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var colony : manager.getAllColonies()) {
            if (colony instanceof Colony c && c.getWorld() != null && server.getLevel(c.getDimension()) == c.getWorld()
                && live.add(c)) colonies.add(c);
        }
        boolean entities = Settings.ENTITIES.get();
        // Identity, not equals/id: a replacement colony must not inherit a lease.
        for (var it = leases.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            Colony c = entry.getKey();
            var tickets = (RegionTickets)entry.getValue().backend;
            if (!live.contains(c) || tickets.level() != c.getWorld() || entities != tickets.entities()) {
                queue.cancel(entry.getValue(), Status.OFF, "removed or changed");
                it.remove();
                last.remove(c);
            }
        }
        Set<UUID> online = new HashSet<>();
        for (var player : server.getPlayerList().getPlayers()) {
            if (!(player instanceof FakePlayer) && !player.hasDisconnected()) online.add(player.getUUID());
        }
        Map<ServerLevel,Map<Integer,Lease>> byLevel = new IdentityHashMap<>();
        for (var c : colonies) {
            Lease l = leases.get(c);
            if (l == null) {
                l = new Lease(new RegionTickets(c, c.getWorld(), entities));
                leases.put(c, l);
                refresh = true;
            }
            byLevel.computeIfAbsent(c.getWorld(), k -> new HashMap<>()).put(c.getID(), l);
            evaluate(c, l, online);
        }
        if (refresh) {
            // One ownership snapshot per dimension, not one full scan per colony.
            for (var l : leases.values()) l.territory = new LinkedHashSet<>();
            byLevel.forEach((world, index) -> manager.getClaimData(world.dimension()).forEach((pos, data) -> {
                if (data == null) return;
                Lease l = index.get(data.getOwningColony());
                if (l != null) l.territory.add(pos.toLong());
            }));
        }
        queue.allocate(Settings.LOCAL.get(), Settings.GLOBAL.get(), refresh);
        queue.tick(Settings.BUDGET.get());
        leases.forEach((c,l) -> {
            if (l.admitted) {
                // Region tickets do not populate ForcedChunksSavedData. Keep this level's
                // entity tick loop awake even after 300 ticks without a local player.
                if (entities) c.getWorld().resetEmptyTime();
                if (clock % 20 == 0 || (l.status == Status.GRACE) != (l.online == 0)) l.measure();
            }
            if (last.put(c,l.status) != l.status && Settings.LOG.get()) LOG.info("{}", describe(c));
        });
    }

    private void evaluate(Colony c, Lease l, Set<UUID> online) {
        var tag = options(c);
        boolean enabled = enabled(c);
        String minimum = rank(c);
        var hall = c.getServerBuildingManager().getTownHall();
        l.online = 0;
        if (!Settings.ENABLED.get() || !enabled || hall == null || hall.getBuildingLevel() < Settings.LEVEL.get()) {
            for (var id : online) if (accepts(minimum, role(c,id))) l.online++;
        }
        if (!tag.isEmpty() && tag.getInt("schemaVersion") != 1) {
            queue.cancel(l, Status.ERROR, "unknown schema");
        } else if (!Settings.ENABLED.get() || !enabled) {
            queue.cancel(l, Status.OFF, "disabled");
        } else if (!Settings.ALLOWED.get().contains(minimum)) {
            queue.cancel(l, Status.LIMITED, "rank not allowed");
        } else if (hall == null || hall.getBuildingLevel() < Settings.LEVEL.get()) {
            queue.cancel(l, Status.LIMITED, "town hall level");
        } else if (!l.present(clock, Settings.GRACE.get(), online, id -> accepts(minimum, role(c,id)))) {
            queue.cancel(l, Status.WAITING, "no eligible player");
        } else {
            queue.request(l);
        }
    }

    String describe(Colony c) {
        var l = leases.get(c);
        String label = c.getDimension().location()+" #"+c.getID()+" rank="+rank(c);
        if (l == null) return label+" not evaluated";
        if (l.admitted) l.measure();
        return label+" "+l.status+" "+l.reason+" online="+l.online+" territory="+l.territory.size()
            +" requested="+(l.admitted ? l.territory.size() : 0)+" own="+l.owned.size()+" covered="+l.covered
            +" ready="+l.ready+" pending="+l.pending.size()+" handoff="+l.handoffs.size()+" limits="+Settings.LOCAL.get()+"/"+Settings.GLOBAL.get()
            +" state="+c.getState();
    }
}
