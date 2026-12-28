package su.tactics.tsubiters;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.pathfinder.Path;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import su.tactics.tsubiters.MainThreadRouteQueue.Cancel;
import su.tactics.tsubiters.MainThreadRouteQueue.Cause;
import su.tactics.tsubiters.MainThreadRouteQueue.Ticket;

/** Selection is per supported type and instance, not a global navigation hook. */
public final class RouteProviders {
    enum Mode { NATIVE, MAIN_THREAD_QUEUE }
    public static final String QA_PROPERTY = "tsubiters.qa.queueBigBiters";
    static final int CAPACITY = 2048, SEARCHES_PER_TICK = 64, MAX_WAIT_TICKS = 64;
    static final long SEARCH_BUDGET_NS = 16_000_000L;
    private static final Map<MinecraftServer, MainThreadRouteQueue<Actor, Path>> QUEUES = new IdentityHashMap<>();

    private RouteProviders() {}

    static Mode select(EntityType<?> type) {
        return Boolean.getBoolean(QA_PROPERTY) && type == TSUBiters.type(BiterTier.BIG)
                ? Mode.MAIN_THREAD_QUEUE : Mode.NATIVE;
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener(RouteProviders::tick);
        NeoForge.EVENT_BUS.addListener(RouteProviders::leave);
        NeoForge.EVENT_BUS.addListener(RouteProviders::stopped);
    }

    private static void tick(ServerTickEvent.Pre event) {
        var queue = QUEUES.get(event.getServer());
        if (queue != null) queue.service(event.getServer().getTickCount());
    }

    private static void leave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof Biter biter && event.getLevel() instanceof ServerLevel level) {
            Actor actor = biter.queuedRoutes();
            if (actor == null) return;
            var server = level.getServer();
            var queue = QUEUES.get(server);
            actor.advanceEpoch();
            if (queue != null) queue.cancel(actor, Cancel.STALE, server.getTickCount());
        }
    }

    private static void stopped(ServerStoppedEvent event) {
        var server = event.getServer();
        var queue = QUEUES.remove(server);
        if (queue != null) queue.close(server.getTickCount());
    }

    public static String queueLedger(MinecraftServer server) {
        var queue = QUEUES.get(server);
        return queue == null ? "submitted=0\nserved=0\ncancelled=0\npending=0\n" : queue.ledger();
    }

    static final class Actor {
        private final Biter mob;
        private long epoch;

        Actor(Biter mob) { this.mob = mob; }
        long epoch() { return epoch; }
        void advanceEpoch() { epoch++; }

        Ticket<Path> submit(Cause cause, Object intent, BooleanSupplier current, Supplier<Path> search) {
            ServerLevel level = (ServerLevel) mob.level();
            var server = level.getServer();
            if (!server.isSameThread()) throw new IllegalStateException("path request off server thread");
            var queue = QUEUES.computeIfAbsent(server, s -> new MainThreadRouteQueue<>(
                    CAPACITY, SEARCHES_PER_TICK, MAX_WAIT_TICKS, SEARCH_BUDGET_NS, System::nanoTime));
            long submittedEpoch = epoch;
            return queue.submit(this, cause, intent, server.getTickCount(),
                    () -> epoch == submittedEpoch && mob.level() == level && mob.isAlive() && !mob.isRemoved()
                            && !mob.isNoAi() && current.getAsBoolean(), search);
        }

        void cancel(Ticket<Path> ticket, Cancel reason) {
            if (ticket == null || !(mob.level() instanceof ServerLevel level)) return;
            var server = level.getServer();
            var queue = QUEUES.get(server);
            if (queue != null) queue.cancel(this, ticket, reason, server.getTickCount());
        }

        void targetChanged() {
            advanceEpoch();
            if (!(mob.level() instanceof ServerLevel level)) return;
            var server = level.getServer();
            var queue = QUEUES.get(server);
            if (queue != null) queue.cancel(this, Cancel.STALE, server.getTickCount());
        }
    }
}
