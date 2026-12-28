package su.tactics.retrogen;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/** Server-side, loaded-chunk-only TSURetrogen public API. See docs/API.md. */
public final class RetrogenApi {
    private static final String RESTORE_PROPERTY = "tsuretrogen.api.restoreEnabled";
    private static final Map<MinecraftServer,Session> SESSIONS = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("tsuretrogen.api");
    private RetrogenApi() {}

    public enum Mode { NORMAL, RESTORE }
    public enum Status {
        APPLIED, NO_CHANGES, ALREADY_PROCESSED, DISABLED, WRONG_THREAD, INVALID_TARGET,
        SERVER_UNAVAILABLE, NOT_LOADED, BUSY, COOLDOWN, PROTECTED, EXCLUDED, LIMIT,
        UNSUPPORTED, STALE, FAILED, INTERRUPTED
    }

    /** Confirmed writes only. Charge only for APPLIED. INTERRUPTED can include an unconfirmed write.
     * retryAfterMillis is nonzero only for COOLDOWN and is not a reservation. */
    public record Result(Status status, int blocksChanged, long retryAfterMillis) {}

    /** Synchronously attempt exactly one chunk in the specified dimension, on the running server thread.
     * No work is queued. Coordinates are chunk coordinates, not block coordinates. */
    public static Result apply(MinecraftServer server, ResourceKey<Level> dimension, int chunkX, int chunkZ, Mode mode) {
        if (server == null || dimension == null || mode == null || !validCoordinate(chunkX) || !validCoordinate(chunkZ))
            return refused(Status.INVALID_TARGET);
        if (!server.isSameThread()) return refused(Status.WRONG_THREAD);
        var session = SESSIONS.get(server);
        if (session == null || session.interrupted) return refused(Status.SERVER_UNAVAILABLE);
        boolean restore = mode == Mode.RESTORE;
        if (restore && !session.restoreEnabled) return refused(Status.DISABLED);
        try (var fence = MutationFence.tryEnter()) {
            if (fence == null || LazyJob.apiJobBusy(server)) return refused(Status.BUSY);
            var level = server.getLevel(dimension);
            if (level == null) return refused(Status.INVALID_TARGET);
            var pos = new ChunkPos(chunkX,chunkZ);
            var live = loaded(level,pos);
            if (live == null) return refused(Status.NOT_LOADED);
            var refused = session.limits.admit(new ApiLimits.Key(dimension,pos.toLong()),restore,server.getTickCount(),System.nanoTime());
            if (refused != null) return refused;
            var result = applyLoaded(level,pos,live,restore);
            if (result.status == Status.INTERRUPTED) {
                session.interrupted = true;
                LOG.warn("TSURetrogen API interrupted after {} confirmed writes; API disabled for this server session; inspect before restart", result.blocksChanged);
            }
            return result;
        } catch (ApiLimits.Exceeded ex) {
            return refused(Status.LIMIT);
        } catch (Exception | LinkageError ex) {
            // No raw exceptions, paths, coordinates, or claim data enter the integration result.
            return refused(Status.FAILED);
        }
    }

    static boolean validCoordinate(int value) { return value >= -Guard.COORD_LIMIT && value <= Guard.COORD_LIMIT; }
    static boolean restoreEnabled(String property) { return "true".equals(property); }
    static Result refused(Status status) { return new Result(status,0,0); }

    private static LevelChunk loaded(ServerLevel level,ChunkPos pos) {
        var live = level.getChunkSource().getChunkNow(pos.x,pos.z);
        return live != null && live.getPos().equals(pos) && live.getFullStatus().isOrAfter(FullChunkStatus.FULL) ? live : null;
    }

    private static Status jobGate(ServerLevel level,ChunkPos pos) throws IOException {
        return switch (LazyJob.apiJobGate(level,pos)) {
            case OPEN -> null;
            case BUSY -> Status.BUSY;
            case EXCLUDED -> Status.EXCLUDED;
        };
    }

    private static boolean protectedHere(Guard guard,ChunkPos pos) {
        try { guard.check(pos); return false; }
        catch (IOException refused) { return true; }
    }

    // RESTORE never promotes empty/skipped/reserved outcomes and never inserts a ledger pair.
    static List<ResourceLocation> eligible(List<ResourceLocation> allowed, Map<ResourceLocation,String> stored, boolean restore) {
        var rules = new ArrayList<ResourceLocation>();
        for (var id : allowed) {
            var prior = stored.get(id);
            if (restore ? "applied".equals(prior) : prior == null) rules.add(id);
        }
        return rules;
    }

    private static Result applyLoaded(ServerLevel level,ChunkPos pos,LevelChunk live,boolean restore) throws Exception {
        Status blocked = jobGate(level,pos);
        if (blocked != null) return refused(blocked);
        var guard = Guard.load(level,SiteMode.NONE);
        if (protectedHere(guard,pos)) return refused(Status.PROTECTED);
        if (live.getHeight() > ApiLimits.MAX_HEIGHT) return refused(Status.LIMIT);
        var allowed = guard.select(null);
        if (allowed.size() > ApiLimits.MAX_RULES) return refused(Status.LIMIT);
        if (allowed.isEmpty()) return refused(Status.NO_CHANGES);
        var stored = guard.states(pos);
        if (allowed.stream().anyMatch(id -> "reserved".equals(stored.get(id)))) return refused(Status.PROTECTED);
        var rules = eligible(allowed,stored,restore);
        if (rules.isEmpty()) return refused(restore ? Status.NO_CHANGES : Status.ALREADY_PROCESSED);
        var batch = Rules.capture(level,pos,rules,guard.groups(),guard.hosts());
        var plan = batch.computeApi(restore);
        if (plan.states().values().stream().anyMatch(state -> state.startsWith("unsupported:"))) return refused(Status.UNSUPPORTED);
        if (restore && plan.after().isEmpty()) return refused(Status.NO_CHANGES);

        // The second snapshot checks rule/biome/host inputs without changing ordinary
        // hashes. Validate current guard, manifest/exclusions and ledger before any write.
        if (loaded(level,pos) != live) return refused(Status.STALE);
        var current = Guard.load(level,SiteMode.NONE);
        if (!guard.fingerprint().equals(current.fingerprint())) return refused(Status.STALE);
        if (protectedHere(current,pos)) return refused(Status.PROTECTED);
        if (!batch.equivalent(Rules.capture(level,pos,rules,current.groups(),current.hosts()))) return refused(Status.STALE);
        if (!plan.before().keySet().equals(plan.after().keySet())) return refused(Status.FAILED);
        var blockEntities = live.getBlockEntitiesPos();
        for (var e : plan.before().entrySet()) {
            var p = e.getKey();
            if (!new ChunkPos(p).equals(pos) || level.isOutsideBuildHeight(p) || blockEntities.contains(p)
                    || !safeHost(current,e.getValue())) return refused(Status.PROTECTED);
            if (live.getBlockState(p) != e.getValue()) return refused(Status.STALE);
        }
        current.verifyCurrent();
        if (loaded(level,pos) != live) return refused(Status.STALE);
        if (protectedHere(current,pos)) return refused(Status.PROTECTED);
        blocked = jobGate(level,pos);
        if (blocked != null) return refused(blocked);
        if (!stored.equals(current.states(pos))) return refused(Status.STALE);
        var transitions = restore ? Map.<ResourceLocation,String>of() : Operations.transitions(plan);
        if (!restore && !plan.after().isEmpty() && !transitions.containsValue("reserved")) return refused(Status.FAILED);
        var finish = new LinkedHashMap<ResourceLocation,String>();
        transitions.forEach((id,state) -> { if (state.equals("reserved")) finish.put(id,"applied"); });
        // No record call in RESTORE, even on failure. NORMAL keeps the same durable state machine.
        if (!transitions.isEmpty()) current.record(pos,transitions,false);
        return write(plan.before(),plan.after(),new Writer<BlockState>() {
            public boolean stillHost(BlockPos p,BlockState expected) {
                return loaded(level,pos) == live && !live.getBlockEntities().containsKey(p)
                        && live.getBlockState(p) == expected && safeHost(current,expected);
            }
            public BlockState set(BlockPos p,BlockState to) { return live.setBlockState(p,to,false); }
            public BlockState read(BlockPos p) { return live.getBlockState(p); }
            public void changed(BlockPos p) { level.getChunkSource().blockChanged(p); }
        }, () -> { if (!finish.isEmpty()) current.record(pos,finish,false); });
    }

    private static boolean safeHost(Guard guard,BlockState state) {
        return guard.hosts().contains(state.getBlock()) && HostPalette.apiStone(state);
    }

    interface Writer<S> {
        boolean stillHost(BlockPos p,S from);
        S set(BlockPos p,S to);
        S read(BlockPos p);
        void changed(BlockPos p);
    }

    static <S> Result write(Map<BlockPos,S> before,Map<BlockPos,S> after,Writer<S> writer,Operations.Reservation finish) {
        int confirmed = 0;
        boolean attempted = false;
        try {
            for (var e : after.entrySet()) {
                var p = e.getKey(); var from = before.get(p); var to = e.getValue();
                if (from == null || from == to || !writer.stillHost(p,from))
                    return new Result(attempted ? Status.INTERRUPTED : Status.STALE,confirmed,0);
                attempted = true; // set() may throw after changing the world
                if (writer.set(p,to) != from || writer.read(p) != to) return new Result(Status.INTERRUPTED,confirmed,0);
                confirmed++;
                writer.changed(p);
            }
            finish.record();
            return new Result(confirmed == 0 ? Status.NO_CHANGES : Status.APPLIED,confirmed,0);
        } catch (Exception | LinkageError ex) {
            return new Result(attempted ? Status.INTERRUPTED : Status.FAILED,confirmed,0);
        }
    }

    private static final class Session {
        final boolean restoreEnabled;
        final ApiLimits limits = new ApiLimits();
        boolean interrupted;
        Session(boolean restoreEnabled) { this.restoreEnabled = restoreEnabled; }
    }

    @EventBusSubscriber(modid="tsuretrogen")
    public static final class Lifecycle {
        private Lifecycle() {}
        @SubscribeEvent(priority=EventPriority.LOWEST)
        public static void started(ServerStartedEvent event) {
            boolean enabled;
            try { enabled = restoreEnabled(System.getProperty(RESTORE_PROPERTY)); }
            catch (SecurityException ex) { enabled = false; }
            SESSIONS.put(event.getServer(),new Session(enabled));
        }
        @SubscribeEvent(priority=EventPriority.HIGHEST)
        public static void stopping(ServerStoppingEvent event) { SESSIONS.remove(event.getServer()); }
        @SubscribeEvent
        public static void stopped(ServerStoppedEvent event) { SESSIONS.remove(event.getServer()); }
    }
}
