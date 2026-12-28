package su.tactics.tsubiters.waves;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.LoggerFactory;
import su.tactics.tsubiters.Biter;
import su.tactics.tsubiters.NavigationConfig;

/** Server-side wave workflow; no client implementation, autostart, or natural spawn changes. */
public final class Waves {
    private static final Map<MinecraftServer, Session> SERVERS = new ConcurrentHashMap<>();
    private static final int MAX_MONITORS = 8;

    private Waves() {}

    private static final class Session {
        final WaveOwnership ledger;
        final Map<ServerLevel, SurfaceCache> terrain = new java.util.IdentityHashMap<>();
        final MarchAlgorithms algorithms = MarchAlgorithms.start();
        final WaveMetrics.Rolling rolling = new WaveMetrics.Rolling();
        final SwarmMapAccess webMap = new SwarmMapAccess();
        final SwarmMapAccess xaeroMap = new SwarmMapAccess();
        final SwarmNetwork xaeroNetwork = new SwarmNetwork();
        final Set<UUID> monitor = new HashSet<>();
        WaveMetrics.Mode mode = WaveMetrics.Mode.BASIC;
        LocalPathTrace.Address selection;
        WaveRun run;

        Session(MinecraftServer server) { ledger = WaveOwnership.get(server); }
    }

    static SurfaceCache surveyCache(ServerLevel level) {
        var s = SERVERS.get(level.getServer());
        return s == null ? null : s.terrain.computeIfAbsent(level, key -> new SurfaceCache());
    }

    public static void register() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(Waves::registerCommands);
        bus.addListener(Waves::started);
        bus.addListener(Waves::stopping);
        bus.addListener(Waves::stopped);
        bus.addListener(Waves::unload);
        bus.addListener((net.neoforged.neoforge.event.level.ChunkEvent.Unload event) -> {
            if (!(event.getLevel() instanceof ServerLevel level)) return;
            var s = SERVERS.get(level.getServer());
            var cache = s == null ? null : s.terrain.get(level);
            var pos = event.getChunk().getPos();
            if (cache != null) cache.unload(pos.x,pos.z);
        });
        bus.addListener((net.neoforged.neoforge.event.OnDatapackSyncEvent event) -> {
            if (event.getPlayer() != null) return;
            var s = SERVERS.get(event.getPlayerList().getServer());
            if (s != null) s.terrain.clear();
        });
        bus.addListener(Waves::entityPost);
        bus.addListener(Waves::entityLeave);
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> refreshSwarm(event));
        bus.addListener((PlayerEvent.PlayerRespawnEvent event) -> refreshSwarm(event));
        bus.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> refreshSwarm(event));
        bus.addListener(EventPriority.HIGHEST, Waves::pre);
        bus.addListener(EventPriority.LOWEST, Waves::post);
    }

    private static void registerCommands(RegisterCommandsEvent event) {
        var waves = Commands.literal("waves");
        waves.then(order(OrderMode.FLAT));
        waves.then(Commands.literal("surface").then(order(OrderMode.SURFACE)));
        waves.then(Commands.literal("towards").then(order(OrderMode.TOWARDS)));
        waves.then(Commands.literal("mixed").then(Commands.argument("origin",BlockPosArgument.blockPos())
                .then(Commands.argument("count",IntegerArgumentType.integer(1,WaveRules.MAX_WAVES))
                        .then(Commands.argument("interval",StringArgumentType.word())
                                .executes(c -> start(c,50,OrderMode.MIXED))))));
        waves.then(Commands.literal("status").executes(c -> status(c.getSource())));
        waves.then(Commands.literal("stop").executes(c -> stop(c.getSource())));
        waves.then(Commands.literal("clear").executes(c -> clear(c.getSource())));
        waves.then(Commands.literal("stats").executes(c -> stats(c.getSource(), null))
                .then(Commands.argument("wave", IntegerArgumentType.integer(1, WaveRules.MAX_WAVES))
                        .executes(c -> stats(c.getSource(), IntegerArgumentType.getInteger(c, "wave")))));
        waves.then(Commands.literal("monitor").then(Commands.literal("on").executes(c -> monitor(c.getSource(), true)))
                .then(Commands.literal("off").executes(c -> monitor(c.getSource(), false))));
        var metrics = Commands.literal("metrics").executes(c -> mode(c.getSource(), null));
        metrics.then(Commands.literal("off").executes(c -> mode(c.getSource(), WaveMetrics.Mode.OFF)))
                .then(Commands.literal("basic").executes(c -> mode(c.getSource(), WaveMetrics.Mode.BASIC)))
                .then(Commands.literal("full").executes(c -> mode(c.getSource(), WaveMetrics.Mode.FULL))
                        .then(Commands.literal("trace").then(Commands.argument("wave", IntegerArgumentType.integer(1, WaveRules.MAX_WAVES))
                                .then(Commands.argument("slot", IntegerArgumentType.integer(1, WaveRules.MAX_SIZE))
                                        .executes(c -> mode(c.getSource(), WaveMetrics.Mode.FULL, new LocalPathTrace.Address(
                                                IntegerArgumentType.getInteger(c, "wave"), IntegerArgumentType.getInteger(c, "slot"))))))));
        waves.then(metrics);
        var algorithm = Commands.literal("algorithm").executes(c -> algorithm(c.getSource(),"status",null));
        for (String action : List.of("list","status","reset"))
            algorithm.then(Commands.literal(action).executes(c -> algorithm(c.getSource(),action,null)));
        for (String action : List.of("set","force"))
            algorithm.then(Commands.literal(action).then(Commands.argument("id",ResourceLocationArgument.id())
                    .suggests((c,b) -> {
                        var s=SERVERS.get(c.getSource().getServer());
                        return s==null ? b.buildFuture() : SharedSuggestionProvider.suggestResource(s.algorithms.ids(),b);
                    }).executes(c -> algorithm(c.getSource(),action,ResourceLocationArgument.getId(c,"id")))));
        waves.then(algorithm);
        event.getDispatcher().register(Commands.literal("tsubiters").requires(s -> s.hasPermission(2)).then(waves));
    }

    private static int algorithm(CommandSourceStack source, String action, ResourceLocation id) {
        var s=SERVERS.get(source.getServer());
        if (s==null) return failure(source,"Server has not finished starting");
        if (action.equals("list")) return ok(source,"Surface algorithms: "+s.algorithms.ids().stream().sorted().toList());
        if (id!=null && !s.algorithms.ids().contains(id)) return failure(source,"Unknown surface algorithm: "+id);
        if (action.equals("set") || action.equals("reset")) s.algorithms.select(id);
        if (action.equals("force")) {
            try {
                if (s.run==null || !s.run.forceAlgorithm(id)) return failure(source,"No active surface march");
            } catch (IllegalArgumentException ex) { return failure(source,ex.getMessage()); }
        }
        return ok(source,"Next surface wave: "+s.algorithms.configured()+(s.run==null ? "" : s.run.algorithmStatus()));
    }

    enum OrderMode { FLAT, SURFACE, TOWARDS, MIXED }

    private static com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack, ?> order(OrderMode mode) {
        return Commands.argument(mode == OrderMode.TOWARDS ? "destination" : "origin", BlockPosArgument.blockPos())
                .then(Commands.argument("count", IntegerArgumentType.integer(1, WaveRules.MAX_WAVES))
                        .then(Commands.argument("interval", StringArgumentType.word())
                                .executes(c -> start(c, WaveRules.DEFAULT_SIZE, mode))
                                .then(Commands.argument("size", IntegerArgumentType.integer(1, WaveRules.MAX_SIZE))
                                        .executes(c -> start(c, IntegerArgumentType.getInteger(c, "size"), mode)))));
    }

    private static int start(CommandContext<CommandSourceStack> context, int size, OrderMode mode) throws CommandSyntaxException {
        var source = context.getSource();
        var player = source.getPlayerOrException();
        var session = SERVERS.get(source.getServer());
        if (session == null) return failure(source, "Server has not finished starting");
        if (player.serverLevel() != source.getLevel()) return failure(source, "The command and player must be in the same dimension");
        if (session.run != null && (!session.run.closed() || !session.run.metrics.done()))
            return failure(source, "Existing series or after-sampling/writer still active: " + session.run.id);
        if (session.ledger.size() != 0) return failure(source, "Use waves clear for previous series " + session.ledger.run()
                + "; outstanding UUIDs=" + session.ledger.size());
        if (!source.getServer().tickRateManager().runsNormally()) return failure(source, "Server gameplay ticks are frozen");
        long tick = source.getServer().getTickCount();
        long activeStart = session.rolling.latest() < tick ? tick : tick + 1;
        WaveRun run;
        try {
            boolean outbound = mode == OrderMode.TOWARDS;
            var origin = outbound ? player.blockPosition() : BlockPosArgument.getBlockPos(context, "origin");
            var destination = outbound ? net.minecraft.world.phys.Vec3.atBottomCenterOf(
                    BlockPosArgument.getBlockPos(context, "destination")) : player.position();
            int count = IntegerArgumentType.getInteger(context, "count");
            int interval = WaveRules.interval(StringArgumentType.getString(context, "interval"));
            run = new WaveRun(source.getLevel(), session.ledger, origin, destination, count, size, interval, tick, activeStart,
                    session.mode, NavigationConfig.hordeMarchMode(), NavigationConfig.groupRoutePlanner(),
                    FMLPaths.GAMEDIR.get().resolve("logs/tsubiters"), session.rolling.snapshot(), session.selection, mode, session.algorithms);
        } catch (IllegalArgumentException bad) {
            return failure(source, bad.getMessage());
        }
        session.run = run;
        String first = mode==OrderMode.MIXED ? "First mixed wave" : "First SMALL wave";
        if (run.birthPending()) return ok(source, first+" waiting for remote surface staging. Fixed target "
                + run.target + "; " + run.status(tick));
        try {
            var error = run.first(tick);
            if (error != null) return failure(source, "Series " + run.id + ": first wave refused (" + error + "); no future order");
        } catch (RuntimeException unexpected) {
            fault(run, tick, unexpected);
            return failure(source, "Series " + run.id + " aborted during birth; see server log and status");
        }
        return ok(source, first+" born immediately. Fixed target " + run.target + "; " + run.status(tick));
    }

    private static int status(CommandSourceStack source) {
        var s = SERVERS.get(source.getServer());
        return ok(source, s == null ? "No server wave session" : s.run == null ? recovered(s) : s.run.status(source.getServer().getTickCount()) + s.run.raid.status());
    }

    private static int stop(CommandSourceStack source) {
        var s = SERVERS.get(source.getServer());
        int stopped = s == null || s.run == null ? 0 : s.run.stopFuture(source.getServer().getTickCount());
        return ok(source, "Canceled unborn waves=" + stopped + "; born waves keep marching");
    }

    private static int clear(CommandSourceStack source) {
        var s = SERVERS.get(source.getServer());
        if (s == null) return failure(source, "No server wave session");
        long tick = source.getServer().getTickCount();
        var run = s.run;
        if (run != null) {
            run.raid.close();
            run.stopFuture(tick, "OP_CLEAR");
        }
        int removed = 0, missing = 0, mismatched = 0, failed = 0;
        var pending = new ArrayList<UUID>();
        for (UUID uuid : s.ledger.identities()) {
            Entity found = null;
            for (var level : source.getServer().getAllLevels()) {
                found = level.getEntity(uuid);
                if (found != null) break;
            }
            if (found == null) { pending.add(uuid); missing++; continue; }
            if (!(found instanceof Biter biter) || !s.ledger.owns(biter)) { pending.add(uuid); mismatched++; continue; }
            var actor = run == null ? null : run.actors.get(uuid);
            if (actor != null) actor.clearInProgress = true;
            try {
                biter.discard();
            } catch (RuntimeException error) {
                LoggerFactory.getLogger("tsubiters.waves").error("Wave clear callback failed for {}", uuid, error);
            } finally {
                if (actor != null) actor.clearInProgress = false;
            }
            if (!biter.isRemoved()) {
                pending.add(uuid);
                failed++;
                continue;
            }
            s.ledger.resolved(biter);
            if (actor != null) {
                actor.removedByClear = true;
                if (actor.mob == biter) run.end(actor, WaveRun.Outcome.CLEARED, tick, "OP_CLEAR");
            }
            if (run != null) run.event(tick, actor == null ? 0 : actor.group.number, uuid, "CLEAR_REMOVED", "verified UUID and owner tag");
            removed++;
        }
        if (run != null && run.active()) run.abort(tick, "OP_CLEAR");
        String report = "Clear series=" + s.ledger.run() + " removed=" + removed + " still unresolved=" + pending.size()
                + " (unloaded/not found=" + missing + ", owner mismatch=" + mismatched + ", removal failed=" + failed + ")";
        if (!pending.isEmpty()) {
            if (run != null) run.event(tick, 0, null, "CLEAR_INCOMPLETE", report + ": " + pending);
            return failure(source, report + "; missing identities " + pending.stream().limit(8).toList()
                    + (pending.size() > 8 ? " (first 8)" : "") + ". No chunks were loaded for clear; revisit known locations and retry.");
        }
        return ok(source, report);
    }

    private static int stats(CommandSourceStack source, Integer wave) {
        var s = SERVERS.get(source.getServer());
        if (s == null) return failure(source, "No server wave session");
        ok(source, s.run == null ? recovered(s) : s.run.stats(wave));
        return ok(source, serverStats(s.rolling));
    }

    private static int monitor(CommandSourceStack source, boolean enabled) throws CommandSyntaxException {
        var p = source.getPlayerOrException();
        var s = SERVERS.get(source.getServer());
        if (s == null) return failure(source, "No server wave session");
        if (enabled && !s.monitor.contains(p.getUUID()) && s.monitor.size() >= MAX_MONITORS) return failure(source, "Monitor subscriber limit");
        if (enabled) s.monitor.add(p.getUUID()); else s.monitor.remove(p.getUUID());
        return ok(source, "Private wave monitor " + (enabled ? "on (every 40 server ticks)" : "off"));
    }

    private static int mode(CommandSourceStack source, WaveMetrics.Mode mode) { return mode(source, mode, null); }

    private static int mode(CommandSourceStack source, WaveMetrics.Mode mode, LocalPathTrace.Address selection) {
        var s = SERVERS.get(source.getServer());
        if (s == null) return failure(source, "No server wave session");
        if (mode != null) { s.mode = mode; s.selection = selection; }
        return ok(source, "Telemetry for next series: " + s.mode + (s.selection == null ? "" : " trace " + s.selection.wave() + " " + s.selection.slot())
                + " (existing series unchanged)");
    }

    private static String recovered(Session s) {
        return s.ledger.size() == 0 ? "No series in this server session; telemetry next=" + s.mode
                : "Recovered cleanup only: series=" + s.ledger.run() + ", outstanding=" + s.ledger.size() + "; no march resumed";
    }

    private static int ok(CommandSourceStack source, String text) { source.sendSuccess(() -> Component.literal(text), false); return 1; }
    private static int failure(CommandSourceStack source, String text) { source.sendFailure(Component.literal(text)); return 0; }

    private static void started(ServerStartedEvent event) {
        SERVERS.put(event.getServer(), new Session(event.getServer()));
    }

    private static void stopping(ServerStoppingEvent event) {
        var session = SERVERS.get(event.getServer());
        if (session == null || session.run == null) return;
        session.run.raid.close();
        if (session.run.closed()) return;
        long tick = event.getServer().getTickCount();
        try {
            if (session.run.active()) session.run.abort(tick, "SERVER_STOPPING");
        } finally {
            session.run.close(tick, true);
        }
    }

    private static void stopped(ServerStoppedEvent event) {
        var session = SERVERS.remove(event.getServer());
        if (session != null && session.run != null) session.run.metrics.awaitAtShutdown();
    }

    private static void unload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var s = SERVERS.get(level.getServer());
        if (s != null) s.terrain.remove(level);
        if (s == null || s.run == null || s.run.level != level) return;
        s.run.raid.close();
        if (s.run.active()) s.run.abort(level.getServer().getTickCount(), "LEVEL_UNLOAD");
    }

    private static void pre(ServerTickEvent.Pre event) {
        var server = event.getServer();
        var session = SERVERS.get(server);
        if (session == null) return;
        long tick = server.getTickCount();
        session.rolling.pre(tick);
        var run = session.run;
        if (run == null) return;
        try {
            if (run.active()) run.step(tick);
            // Exactly one series can own this server's ledger. Its raid outlives march telemetry.
            if (server.tickRateManager().runsNormally()) run.raid.tick(tick);
        } catch (RuntimeException exception) { fault(run, tick, exception); }
    }

    private static void fault(WaveRun run, long tick, RuntimeException exception) {
        LoggerFactory.getLogger("tsubiters.waves").error("Abort wave series {} at server tick {}", run.id, tick, exception);
        run.raid.close();
        if (run.active()) run.abort(tick, "CONTROLLER_EXCEPTION");
    }

    private static void post(ServerTickEvent.Post event) {
        var server = event.getServer();
        var s = SERVERS.get(server);
        if (s == null) return;
        int tick = server.getTickCount();
        var history = server.getTickTimesNanos();
        var sample = s.rolling.post(tick, history[Math.floorMod(tick, history.length)]);
        var run = s.run;
        s.webMap.post(run, SwarmMap.mode(), tick);
        var xaeroMode = NavigationConfig.xaeroMode();
        s.xaeroMap.post(run, xaeroMode, tick);
        s.xaeroNetwork.post(server, run, s.xaeroMap, xaeroMode, tick, NavigationConfig.xaeroIntervalTicks());
        if (run != null) run.sample(sample, s.rolling.thisTickCost());
        if (tick % 40 == 0 && !s.monitor.isEmpty()) {
            long start = System.nanoTime();
            var notice = Component.literal((run == null ? recovered(s) : run.stats(null)) + " | " + serverStats(s.rolling));
            s.monitor.removeIf(uuid -> {
                var p = server.getPlayerList().getPlayer(uuid);
                if (p == null || !p.hasPermissions(2)) return true;
                p.sendSystemMessage(notice);
                return false;
            });
            if (run != null && !run.closed()) run.monitorCharge(System.nanoTime() - start);
        }
    }

    private static String serverStats(WaveMetrics.Rolling rolling) {
        var summary = WaveMetrics.statistics(rolling.snapshot());
        return "last " + summary.get("count") + " server ticks: TPS=" + format(summary.get("tps"), 1)
                + " MSPT mean/p50/p95/p99/max=" + format(summary.get("workMeanNs"), 1e6) + "/" + format(summary.get("p50Ns"), 1e6)
                + "/" + format(summary.get("p95Ns"), 1e6) + "/" + format(summary.get("p99Ns"), 1e6) + "/" + format(summary.get("maxNs"), 1e6)
                + " ≥50/100/200ms=" + val(summary.get("ticksGe50ms")) + "/" + val(summary.get("ticksGe100ms")) + "/" + val(summary.get("ticksGe200ms"))
                + " heap peak MiB=" + format(summary.get("peakSampledHeapBytes"), 1 << 20) + " GC=" + val(summary.get("gcDeltaCount")) + "/" + val(summary.get("gcDeltaMs")) + "ms";
    }

    private static String format(Object n, double divisor) { return n instanceof Number value ? String.format(Locale.ROOT, "%.2f", value.doubleValue() / divisor) : "n/a"; }
    private static String val(Object v) { return v == null ? "n/a" : v.toString(); }

    public static boolean skipShallowPush(Biter a,Biter b) {
        if (!(a.level() instanceof ServerLevel level) || b.level()!=level) return false;
        var session=SERVERS.get(level.getServer());
        var run=session==null ? null : session.run;
        if (run==null || run.level!=level) return false;
        var x=run.actors.get(a.getUUID()); var y=run.actors.get(b.getUUID());
        if (x==null || y==null || x.mob!=a || y.mob!=b || x.group!=y.group || x.group.phase!=WaveRun.Phase.MARCH
                || x.outcome!=WaveRun.Outcome.IN_FLIGHT || y.outcome!=WaveRun.Outcome.IN_FLIGHT || x.group.driver==null) return false;
        var traffic=x.group.driver.traffic();
        return traffic!=null && traffic.soft && run.ledger.owns(a) && run.ledger.owns(b) && traffic.skip(x.member(),y.member());
    }

    public static boolean ownsArrival(Biter biter, WaveArrival arrival) {
        if (!(biter.level() instanceof ServerLevel level)) return false;
        var s = SERVERS.get(level.getServer());
        return s != null && s.ledger.owns(biter, arrival);
    }

    /** A hit raises personal interest; it is not a sighting and cannot supply a position. */
    public static void raidDamage(Biter biter, net.minecraft.world.entity.player.Player attacker) {
        if (!(biter.level() instanceof ServerLevel level) || attacker.level() != level || !biter.waveRaid()) return;
        var session = SERVERS.get(level.getServer());
        if (session != null && session.run != null && session.run.level == level)
            session.run.raid.damage(biter, attacker.getUUID());
    }

    private static void entityPost(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Biter biter)) return;
        var arrival = biter.waveArrival();
        if ((!biter.waveMarching() && arrival == null && !biter.waveRaid()) || !(biter.level() instanceof ServerLevel level)) return;
        var s = SERVERS.get(level.getServer());
        if (s == null) return;
        var run = s.run;
        if (biter.waveRaid() && run != null) run.raid.post(biter, level.getServer().getTickCount());
        if (biter.waveMarching() && run != null) run.post(biter, level.getServer().getTickCount());
        if (arrival != null) {
            boolean owned = s.ledger.owns(biter, arrival);
            biter.postWaveArrival(owned, owned && run != null && run.arrivalTailInFlight(biter.getUUID(), arrival));
        }
    }

    private static void entityLeave(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof Biter biter) || !(event.getLevel() instanceof ServerLevel level)) return;
        var s = SERVERS.get(level.getServer());
        if (s == null) return;
        if (s.run != null) {
            s.run.raid.leave(biter);
            s.run.leave(biter, level.getServer().getTickCount());
        }
        var why = biter.getRemovalReason();
        if (why == Entity.RemovalReason.DISCARDED || why == Entity.RemovalReason.KILLED) s.ledger.resolved(biter);
    }

    // Deliver on the next POST, after vanilla's world/respawn packet, even if the dimension is unchanged.
    private static void refreshSwarm(PlayerEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.connection == null) return;
        var session = SERVERS.get(player.serverLevel().getServer());
        if (session != null) session.xaeroNetwork.forget(player.connection.getConnection());
    }

    static SwarmMap.Frame mapSnapshot(MinecraftServer server) {
        var session = SERVERS.get(server);
        return session == null ? SwarmMapSnapshot.EMPTY : session.webMap.snapshot(session.run, SwarmMap.mode(), server.getTickCount());
    }

    /** Exact vanilla block/random chunk tick entry, distinct from ticket state and entity POST. */
    public static void blockChunkTick(ServerLevel level, ChunkPos chunk) {
        var s = SERVERS.get(level.getServer());
        if (s != null && s.run != null && s.run.level == level && s.run.observesChunks(level.getServer().getTickCount()))
            s.run.window.blockTick(chunk);
    }
}
