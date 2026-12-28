package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import su.tactics.tsubiters.HordeMarchChunks;
import su.tactics.tsubiters.HordeMarchChunks.Chunk;
import su.tactics.tsubiters.HordeMarchChunks.March;

/** Transient tickets only; never calls getChunk(create=true), forceChunk, or waits on a future. */
final class MarchWindow {
    private static final TicketType<UUID> TICKET = TicketType.create("tsubiters:waves", Comparator.<UUID>naturalOrder());
    private static final int RADIUS = 2; // 33 (FULL) - 2 = 31 (ENTITY_TICKING).
    static final int READS_PER_TICK = 12, IN_FLIGHT = 32, KNOWN_LIMIT = 3072;
    static final int PROOF_TTL = 240, RETRY_TICKS = 80;
    private static final Comparator<Chunk> ORDER = Comparator.comparingInt(Chunk::x).thenComparingInt(Chunk::z);
    private static final int VALIDATED_DATA_VERSION = 3955; // MC 1.21.1; do not assume older layouts are load-only.

    // Both real access and the offline harness call the same reconciliation; a read is raw chunk storage only.
    record Access(Predicate<Chunk> full, Predicate<Chunk> ticking, Function<Chunk, CompletableFuture<Optional<CompoundTag>>> read,
                  Consumer<Chunk> acquire, Consumer<Chunk> release, Runnable keepWorldTicking, BooleanSupplier hasPlayers) {}
    private record Evidence(long observed, ChunkStatus status, String failure) {
        boolean proves(ChunkStatus required) { return status != null && status.isOrAfter(required); }
    }
    private record Probe(long started, CompletableFuture<Optional<CompoundTag>> future) {}
    private record Dependency(Chunk cell, ChunkStatus strongest, Map<ChunkStatus, Integer> ticketsByStatus) {}
    private record ReadNeed(Chunk cell, int tickets, boolean seen, boolean failed) {}
    private record Certificate(String failure, int approved) {}

    final String dimension;
    final UUID owner;
    final HordeMarchChunks.Mode mode;
    final Set<Chunk> held = new HashSet<>();
    private final Access world;
    private final LinkedHashMap<Chunk, Evidence> cache = new LinkedHashMap<>(16, .75f, true);
    private final Map<Chunk, Probe> reads = new LinkedHashMap<>();
    private Map<March, Set<Chunk>> committed = Map.of(), requested = Map.of(), last = Map.of();
    private List<Dependency> need = List.of();
    private List<Chunk> tickets = List.of(); // bit positions in the current (at most 24) candidate set
    private Set<Chunk> candidates = Set.of(), desired = Set.of();
    private Chunk focusTicket;
    private final ChunkReadiness readiness = new ChunkReadiness();
    private int epoch;
    private String state = "EMPTY", detail, lastCertificateWait;
    private final Map<Chunk, Integer> chunkTicks = new HashMap<>(), entityPosts = new HashMap<>();
    long acquired, released, waitTicks, sampledWindowTicks, entityReadyChunkTicks, loadedChunkTicks, blockChunkTicks, observedPosts;
    long readsStarted, readsMissing, readErrors, reconcileNs;
    private long addErrors, removeErrors;
    private long externalReadyTicks, mixedReadyTicks, ownedReadyTicks, ownedReadyTicksWithoutPlayers, ownedPostsWithoutPlayers;
    private int peakEvidence, peakPending, pendingAtClose;
    int peakHeld, peakLoaded;

    MarchWindow(ServerLevel level, UUID owner, HordeMarchChunks.Mode mode) {
        this(level.dimension().location().toString(), owner, mode, new Access(
                c -> level.getChunkSource().getChunkNow(c.x(), c.z()) != null,
                c -> level.isPositionEntityTicking(new BlockPos(c.x() << 4, 0, c.z() << 4)),
                c -> level.getChunkSource().chunkMap.read(pos(c)),
                c -> level.getChunkSource().addRegionTicket(TICKET, pos(c), RADIUS, owner, true),
                c -> level.getChunkSource().removeRegionTicket(TICKET, pos(c), RADIUS, owner, true),
                level::resetEmptyTime, () -> !level.players().isEmpty()));
    }

    MarchWindow(String dimension, UUID owner, HordeMarchChunks.Mode mode, Access world) {
        this.dimension = dimension;
        this.owner = owner;
        this.mode = mode;
        this.world = world;
    }

    record View(String state, Set<Chunk> allowed, int epoch) {
        boolean ready() { return state.equals("READY"); }
        boolean movable() { return ready() || state.equals("PARTIAL"); }
    }

    /** Re-observe the current geometry from a same-tick strict reconcile result, without admitting anything. */
    View movementView(View full, Map<March, Set<Chunk>> active) {
        if (mode != HordeMarchChunks.Mode.PHYSICAL_WITHOUT_PLAYERS || full.ready() || full.epoch() != epoch
                || full.state().equals("EMPTY")) return full;
        var allowed = new HashSet<>(around(active));
        if (allowed.isEmpty() || !desired.containsAll(allowed)) return full;
        allowed.removeIf(c -> !ready(c));
        if (active.values().stream().anyMatch(centres -> !allowed.containsAll(centres))) return full;
        return new View("PARTIAL", Set.copyOf(allowed), full.epoch());
    }

    View reconcile(Map<March, Set<Chunk>> occupied, WaveMetrics metrics, long tick) {
        return reconcile(occupied, Map.of(), metrics, tick);
    }

    /** active is the occupied part of demand, with the same keys/centres and no staging entries. */
    View reconcile(Map<March, Set<Chunk>> occupied, Map<March, Set<Chunk>> active, WaveMetrics metrics, long tick) {
        long start = System.nanoTime();
        try {
            boolean physical = mode == HordeMarchChunks.Mode.PHYSICAL_WITHOUT_PLAYERS;
            if (!last.equals(occupied)) {
                last = Map.copyOf(occupied);
                var oldDesired = desired;
                var byMarch = new HashMap<March, Set<Chunk>>();
                last.forEach((march, cells) -> { if (!cells.isEmpty()) byMarch.put(march, around(cells)); });
                requested = Map.copyOf(byMarch);
                desired = union(requested);
                if (physical && metrics.enabled()) readiness.demand(oldDesired, desired, tick, System.nanoTime(),
                        update -> metrics.chunkRequest(dimension, owner, update));
                // Do not retain a canceled march's exclusive tickets while another waits. Desired overlap
                // and the committed tail of continuing marches survive until the replacement is ready.
                var retained = new HashMap<>(committed);
                retained.keySet().retainAll(requested.keySet());
                committed = Map.copyOf(retained);
                var keep = new HashSet<>(desired);
                keep.addAll(union(committed));
                for (Chunk c : sorted(held)) if (!keep.contains(c)) drop(c, metrics, tick);
                epoch++;
            }
            pollReads();
            if (desired.isEmpty()) {
                releaseAll(metrics, tick);
                return status("EMPTY", null);
            }
            if (!physical) {
                // No distant requests, only actual readiness at occupied chunks. Each further path column
                // must still pass terrain checks, as in PLAYERS_ONLY before N8.
                boolean ready = occupied.values().stream().flatMap(Set::stream).allMatch(this::ready);
                return status(ready ? "READY" : "PASSIVE_WAIT", ready ? null : "OCCUPIED_CHUNK_NOT_READY");
            }
            // Geometry is already bounded by occupied bodies (nine cells per centre) and staging.
            // Never charge an externally ticking cell against the 24 tickets we may acquire.

            // Readiness and admission are different. An unowned chunk already ticking costs no ticket
            // and requires no halo proof. Re-observe it every reconciliation; never credit it as owned.
            var missing = new HashSet<Chunk>();
            for (Chunk c : desired) if (!held.contains(c) && !ready(c)) missing.add(c);
            var moving = new HashMap<March, Set<Chunk>>();
            active.forEach((march, centres) -> {
                Set<Chunk> cells = requested.get(march);
                if (cells != null && centres.equals(last.get(march))) moving.put(march, cells);
            });
            var activeCells = union(moving);
            int room = WaveRules.MAX_TICKETS - held.size();
            String budgetWait = null;
            if (missing.size() > room) {
                budgetWait = "held=" + held.size() + ", needed=" + missing.size() + "/" + WaveRules.MAX_TICKETS;
                missing.retainAll(activeCells); // never admit staging individually
                if (missing.isEmpty() || missing.size() > room) return waiting("WINDOW_BUDGET", budgetWait, moving, metrics, tick);
            }
            if (!candidates.equals(missing)) {
                candidates = Set.copyOf(missing);
                tickets = sorted(candidates);
                need = footprint(tickets);
            }
            if (!missing.isEmpty()) {
                int activeMask = 0;
                for (int i = 0; i < tickets.size(); i++) if (activeCells.contains(tickets.get(i))) activeMask |= 1 << i;
                var proof = certificate(tick, !moving.isEmpty(), activeMask);
                int approved = proof.failure() == null ? (1 << tickets.size()) - 1 : proof.approved() & activeMask;
                for (int adds = 0; approved != 0 && adds < WaveRules.ADDS_PER_TICK; adds++) {
                    int activeApproved = approved & activeMask;
                    int bit = Integer.lowestOneBit(activeApproved != 0 ? activeApproved : approved);
                    acquire(tickets.get(Integer.numberOfTrailingZeros(bit)), metrics, tick);
                    approved &= ~bit;
                }
                if (proof.failure() != null) {
                    lastCertificateWait = proof.failure();
                    if (budgetWait == null) return waiting("CERTIFICATE_WAIT", proof.failure(), moving, metrics, tick);
                }
            }
            if (budgetWait != null) return waiting("WINDOW_BUDGET", budgetWait, moving, metrics, tick);
            for (Chunk c : sorted(desired)) {
                String failure = readinessFailure(c);
                if (failure != null) return waiting("READINESS_WAIT", location(c) + ":" + failure
                        + (held.contains(c) ? ":OWNED" : ":UNOWNED"), moving, metrics, tick);
            }
            for (Chunk c : sorted(held)) if (!desired.contains(c)) drop(c, metrics, tick);
            var ownedByMarch = new HashMap<March, Set<Chunk>>();
            requested.forEach((march, cells) -> {
                var owned = new HashSet<>(cells);
                owned.retainAll(held);
                if (!owned.isEmpty()) ownedByMarch.put(march, Set.copyOf(owned));
            });
            committed = Map.copyOf(ownedByMarch);
            if (held.isEmpty()) externalReadyTicks++;
            else if (!held.containsAll(desired)) mixedReadyTicks++;
            else {
                ownedReadyTicks++;
                if (!world.hasPlayers.getAsBoolean()) ownedReadyTicksWithoutPlayers++;
            }
            return status("READY", null);
        } finally {
            reconcileNs += System.nanoTime() - start;
            // Region tickets do not bypass the dimension's 300-tick empty gate. Keep it open only while
            // there are owned tickets; the native distance manager still gates each chunk's ticks.
            if (!held.isEmpty()) world.keepWorldTicking.run();
        }
    }

    private View waiting(String value, String detail, Map<March, Set<Chunk>> moving, WaveMetrics metrics, long tick) {
        if (!moving.isEmpty() && !held.isEmpty()) {
            var retained = new HashMap<>(committed);
            moving.forEach((march, cells) -> {
                var confirmed = new HashSet<Chunk>();
                boolean replacementReady = true;
                for (Chunk c : cells) {
                    if (!ready(c)) replacementReady = false;
                    else if (held.contains(c)) confirmed.add(c);
                }
                // A different march or staging may keep the full window waiting. Commit a local
                // handover only after this march's whole replacement is live, not merely certified.
                // Keep exactly the last complete handover, not the union of every partial
                // window visited since. All occupied centres and the current fringe are already
                // protected by desired, including a real straggler several chunks behind.
                if (!replacementReady) return;
                if (confirmed.isEmpty()) retained.remove(march);
                else retained.put(march, Set.copyOf(confirmed));
            });
            committed = Map.copyOf(retained);
            var tail = union(committed);
            for (Chunk c : sorted(held)) if (!desired.contains(c) && !tail.contains(c)) drop(c, metrics, tick);
        }
        return status(value, detail);
    }

    private void acquire(Chunk c, WaveMetrics metrics, long tick) {
        // Journal before the API call so abort can withdraw even a partially applied add.
        held.add(c);
        peakHeld = Math.max(peakHeld, held.size());
        var request = metrics.enabled() ? readiness.begin(ChunkReadiness.Kind.REGION_TICKET, c, tick, System.nanoTime()) : null;
        try {
            world.acquire.accept(c);
        } catch (RuntimeException error) {
            addErrors++;
            throw error;
        } finally {
            if (request != null) metrics.chunkRequest(dimension, owner, request);
        }
        acquired++;
        report(metrics, tick, "ACQUIRE", c, true, null, null, null, null);
    }

    private View status(String value, String detail) {
        state = value;
        this.detail = detail;
        if (!value.equals("READY") && !value.equals("EMPTY")) waitTicks++;
        return new View(value, desired, epoch);
    }

    boolean fitsWithHeld(Map<March, Set<Chunk>> occupied) {
        int needed = held.size();
        for (Chunk c : around(occupied)) if (!held.contains(c) && !ready(c) && ++needed > WaveRules.MAX_TICKETS) return false;
        return true;
    }

    Set<Chunk> covered(Map<March, Set<Chunk>> occupied) {
        var cells = around(occupied);
        return cells.stream().allMatch(this::ready) ? cells : Set.of();
    }

    String stateText() { return detail == null ? state : state + " (" + detail + ")"; }

    private static Set<Chunk> around(Map<March, Set<Chunk>> occupied) {
        var result = new HashSet<Chunk>();
        for (var group : occupied.values()) result.addAll(around(group));
        return Set.copyOf(result);
    }

    private static Set<Chunk> around(Set<Chunk> centres) {
        var result = new HashSet<Chunk>();
        for (Chunk centre : centres) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
            result.add(new Chunk(centre.x() + dx, centre.z() + dz));
        return Set.copyOf(result);
    }

    private static Set<Chunk> union(Map<March, Set<Chunk>> byMarch) {
        var cells = new HashSet<Chunk>();
        byMarch.values().forEach(cells::addAll);
        return Set.copyOf(cells);
    }

    private static final class Halo {
        // Propagation admits statuses out to MAX_LEVEL. Also include exactly what the loading
        // pyramid tests in ChunkGenerationTask.canLoadWithoutGeneration for each of those targets.
        static final Map<Chunk, ChunkStatus> ONE_TICKET = build();
        private static Map<Chunk, ChunkStatus> build() {
            var shape = new HashMap<Chunk, ChunkStatus>();
            int entity = ChunkLevel.byStatus(FullChunkStatus.ENTITY_TICKING);
            if (ChunkLevel.byStatus(FullChunkStatus.FULL) - entity != RADIUS) throw new IllegalStateException("unsupported ticket levels");
            int halo = ChunkLevel.MAX_LEVEL - entity;
            for (int dx = -halo; dx <= halo; dx++) for (int dz = -halo; dz <= halo; dz++) {
                ChunkStatus status = ChunkLevel.generationStatus(entity + Math.max(Math.abs(dx), Math.abs(dz)));
                merge(shape, new Chunk(dx, dz), status);
                if (status == ChunkStatus.EMPTY) continue;
                var needs = ChunkPyramid.LOADING_PYRAMID.getStepTo(status).accumulatedDependencies();
                int r = needs.getRadius();
                for (int u = -r; u <= r; u++) for (int v = -r; v <= r; v++)
                    merge(shape, new Chunk(dx + u, dz + v), needs.get(Math.max(Math.abs(u), Math.abs(v))));
            }
            return Map.copyOf(shape);
        }
    }

    private static void merge(Map<Chunk, ChunkStatus> map, Chunk at, ChunkStatus need) {
        map.merge(at, need, (a, b) -> a.isOrAfter(b) ? a : b);
    }

    private static List<Dependency> footprint(List<Chunk> candidate) {
        var shape = new HashMap<Chunk, Map<ChunkStatus, Integer>>();
        for (int i = 0; i < candidate.size(); i++) {
            Chunk c = candidate.get(i);
            int bit = 1 << i;
            for (var entry : Halo.ONE_TICKET.entrySet()) {
                Chunk delta = entry.getKey();
                shape.computeIfAbsent(new Chunk(c.x() + delta.x(), c.z() + delta.z()), key -> new HashMap<>())
                        .merge(entry.getValue(), bit, (a, b) -> a | b);
            }
        }
        var ordered = new ArrayList<Dependency>();
        for (Chunk c : sorted(shape.keySet())) {
            var byStatus = shape.get(c);
            ChunkStatus strongest = ChunkStatus.EMPTY;
            for (ChunkStatus required : byStatus.keySet()) if (required.isOrAfter(strongest)) strongest = required;
            ordered.add(new Dependency(c, strongest, byStatus));
        }
        return ordered;
    }

    private Certificate certificate(long tick, boolean individual, int activeMask) {
        String blocker = null, firstPending = null;
        int unresolved = 0, unprovenTickets = 0, cooling = 0;
        var pendingReads = new ArrayList<ReadNeed>();
        for (var dependency : need) {
            Chunk c = dependency.cell();
            ChunkStatus required = dependency.strongest();
            var seen = cache.get(c);
            boolean proves = seen != null && seen.proves(required);
            long age = seen == null ? Long.MAX_VALUE : tick - seen.observed();
            if (proves && age < PROOF_TTL) continue;
            // Use current live FULL as proof, not a forever-positive cache and not an EMPTY protochunk.
            if (world.full.test(c)) continue;
            unresolved++;
            int unprovenHere = 0;
            if (individual) {
                for (var demand : dependency.ticketsByStatus().entrySet())
                    if (seen == null || age >= PROOF_TTL || !seen.proves(demand.getKey())) unprovenHere |= demand.getValue();
                unprovenTickets |= unprovenHere;
            }
            if (seen != null && age < RETRY_TICKS) {
                cooling |= unprovenHere;
                if (blocker == null) blocker = location(c) + ":" + (seen.failure() == null
                        ? "BELOW_REQUIRED:" + seen.status() : seen.failure()) + ":need=" + required;
            } else {
                boolean pending = reads.containsKey(c);
                if (firstPending == null) firstPending = location(c) + (pending ? ":READ_PENDING" : ":PROOF_NOT_CURRENT") + ":need=" + required;
                if (!pending) pendingReads.add(new ReadNeed(c, unprovenHere, seen != null, seen != null && !proves));
            }
        }
        // Read a shared dependency at most once per pass. Finish a viable halo before spending
        // the bounded disk budget on distant ones that would age out while scanned round-robin.
        int viable = unprovenTickets & ~cooling;
        int preferred = (viable & activeMask) != 0 ? viable & activeMask : viable;
        int oldFocus = focusTicket == null ? -1 : tickets.indexOf(focusTicket);
        int focus = oldFocus >= 0 ? (1 << oldFocus) & preferred : 0;
        if (focus == 0) focus = Integer.lowestOneBit(preferred);
        focusTicket = focus == 0 ? null : tickets.get(Integer.numberOfTrailingZeros(focus));
        var unseen = new ArrayList<Chunk>();
        var retry = new ArrayList<Chunk>();
        for (var read : pendingReads) {
            if (!individual || (read.tickets() & focus) != 0 || (focus == 0 && read.failed()))
                (read.seen() ? retry : unseen).add(read.cell());
        }
        int remaining = startReads(unseen, tick, READS_PER_TICK);
        startReads(retry, tick, remaining);
        return new Certificate(unresolved == 0 ? null : "unproven=" + unresolved + "/" + need.size() + ", first="
                + (blocker == null ? firstPending : blocker), ~unprovenTickets);
    }

    private int startReads(List<Chunk> cells, long tick, int budget) {
        for (Chunk c : cells) {
            if (budget == 0 || reads.size() == IN_FLIGHT) break;
            --budget;
            cache.remove(c); // one combined slot per cached or pending cell
            while (cache.size() + reads.size() >= KNOWN_LIMIT) cache.pollFirstEntry();
            readsStarted++;
            try {
                // ChunkStorage.read -> IOWorker.loadAsync, never the chunk generation scheduler.
                reads.put(c, new Probe(tick, world.read.apply(c)));
            } catch (RuntimeException error) {
                remember(c, new Evidence(tick, null, "READ_ERROR"));
            }
            peakPending = Math.max(peakPending, reads.size());
            peakEvidence = Math.max(peakEvidence, cache.size() + reads.size());
        }
        return budget;
    }

    private void pollReads() {
        for (var it = reads.entrySet().iterator(); it.hasNext();) {
            var e = it.next();
            var probe = e.getValue();
            if (!probe.future().isDone()) continue;
            var data = probe.future().isCompletedExceptionally() ? new Evidence(probe.started(), null, "READ_ERROR")
                    : inspect(e.getKey(), probe.started(), probe.future().getNow(Optional.empty()));
            remember(e.getKey(), data);
            it.remove();
        }
    }

    private void remember(Chunk c, Evidence data) {
        cache.put(c, data);
        if (data.status() == null) readsMissing++;
        if ("READ_ERROR".equals(data.failure())) readErrors++;
    }

    private static Evidence inspect(Chunk c, long tick, Optional<CompoundTag> raw) {
        if (raw.isEmpty()) return new Evidence(tick, null, "MISSING_ON_DISK");
        var tag = raw.get();
        if (!tag.contains("DataVersion", Tag.TAG_INT) || tag.getInt("DataVersion") != VALIDATED_DATA_VERSION)
            return new Evidence(tick, null, "UNSUPPORTED_DATA_VERSION");
        if (!tag.contains("xPos", Tag.TAG_INT) || tag.getInt("xPos") != c.x()
                || !tag.contains("zPos", Tag.TAG_INT) || tag.getInt("zPos") != c.z())
            return new Evidence(tick, null, "CHUNK_POSITION_MISMATCH");
        if (!tag.contains("Status", Tag.TAG_STRING) || !tag.contains("sections", Tag.TAG_LIST) || tag.contains("below_zero_retrogen"))
            return new Evidence(tick, null, "UNSUPPORTED_CHUNK_NBT");
        var id = ResourceLocation.tryParse(tag.getString("Status"));
        var status = id == null ? null : BuiltInRegistries.CHUNK_STATUS.getOptional(id).orElse(null);
        return new Evidence(tick, status, status == null ? "UNRECOGNIZED_STATUS" : null);
    }

    boolean ready(Chunk c) { return readinessFailure(c) == null; }

    String readinessFailure(Chunk c) {
        if (!world.full.test(c)) return "CHUNK_NOT_FULL_IN_MEMORY";
        return world.ticking.test(c) ? null : "NOT_TICKING";
    }

    void blockTick(ChunkPos pos) {
        var c = new Chunk(pos.x, pos.z);
        if (desired.contains(c) || held.contains(c)) chunkTicks.merge(c, 1, Integer::sum);
    }

    void entityPost(ChunkPos pos) {
        var c = new Chunk(pos.x, pos.z);
        if (desired.contains(c) || held.contains(c)) entityPosts.merge(c, 1, Integer::sum);
        if (held.contains(c) && !world.hasPlayers.getAsBoolean()) ownedPostsWithoutPlayers++;
    }

    void sample(WaveMetrics metrics, long tick) {
        var watch = new HashSet<>(desired);
        watch.addAll(held);
        watch.addAll(chunkTicks.keySet());
        watch.addAll(entityPosts.keySet());
        if (watch.isEmpty()) return;
        int loaded = 0, ready = 0, block = 0, posts = 0;
        for (Chunk c : watch) {
            boolean l = world.full.test(c);
            boolean r = l && world.ticking.test(c);
            if (r && metrics.enabled() && readiness.awaiting(c)) {
                boolean owned = held.contains(c);
                readiness.ready(c, tick, System.nanoTime(), update -> {
                    if (owned) metrics.chunkRequest(dimension, owner, update);
                    else {
                        // ChunkReadiness's original REQUEST_READY emitter labels all completions as owned.
                        var req = update.request();
                        metrics.row(WaveMetrics.File.CHUNKS, tick, dimension, update.event(), c.x(), c.z(), false, true, true,
                                null, null, owner, req.id(), req.kind(), req.tick(), update.elapsedTicks(), update.elapsedNs(), "EXTERNAL_ENTITY_READY_POST");
                    }
                });
            }
            int b = chunkTicks.getOrDefault(c, 0), p = entityPosts.getOrDefault(c, 0);
            loaded += l ? 1 : 0;
            ready += r ? 1 : 0;
            block += b;
            posts += p;
            if (metrics.full()) report(metrics, tick, "SAMPLE", c, held.contains(c), l, r, b, p);
        }
        boolean changed = metrics.full() || tick % 20 == 0;
        if (changed) report(metrics, tick, state, null, held.size(), loaded, ready, block, posts);
        sampledWindowTicks++;
        peakLoaded = Math.max(peakLoaded, loaded);
        loadedChunkTicks += loaded;
        entityReadyChunkTicks += ready;
        blockChunkTicks += block;
        observedPosts += posts;
        chunkTicks.clear();
        entityPosts.clear();
    }

    void releaseAll(WaveMetrics metrics, long tick) {
        // If native removal throws, still withdraw the other tickets. Retry each ambiguous native
        // removal once: removing the same typed ticket/key a second time is idempotent on this pin.
        var retry = new ArrayList<Chunk>();
        RuntimeException failure = null;
        for (Chunk c : sorted(held)) try { drop(c, metrics, tick); }
        catch (RuntimeException error) {
            if (held.contains(c)) retry.add(c);
            else failure = accumulate(failure, error);
        }
        for (Chunk c : retry) try { drop(c, metrics, tick); }
        catch (RuntimeException error) { failure = accumulate(failure, error); }
        committed = Map.of();
        if (failure != null) throw failure;
    }

    private static RuntimeException accumulate(RuntimeException failure, RuntimeException error) {
        if (failure == null) return error;
        if (failure != error) failure.addSuppressed(error);
        return failure;
    }

    void closeRequests(WaveMetrics metrics, long tick, String reason) {
        pollReads();
        pendingAtClose = reads.size();
        // No callbacks hold this window or the level. Already queued disk reads may finish independently.
        reads.clear();
        cache.clear();
        need = List.of();
        tickets = List.of();
        candidates = Set.of();
        focusTicket = null;
        if (metrics.enabled()) readiness.close(tick, System.nanoTime(), reason, update -> metrics.chunkRequest(dimension, owner, update));
    }

    private void drop(Chunk c, WaveMetrics metrics, long tick) {
        if (!held.contains(c)) return;
        try {
            world.release.accept(c);
        } catch (RuntimeException error) {
            removeErrors++;
            throw error;
        }
        held.remove(c);
        released++;
        if (metrics.enabled() && readiness.awaiting(c)) {
            var canceled = readiness.cancel(ChunkReadiness.Kind.REGION_TICKET, c, tick, System.nanoTime(), "TICKET_WITHDRAWN_BEFORE_READY");
            if (canceled != null) metrics.chunkRequest(dimension, owner, canceled);
        }
        report(metrics, tick, "RELEASE", c, false, null, null, null, null);
    }

    Map<String, Object> summary() {
        var out = new LinkedHashMap<String, Object>();
        out.put("ticketAdds", acquired); out.put("ticketRemoves", released); out.put("heldAtClose", held.size());
        out.put("ticketAddExceptions", addErrors); out.put("ticketRemoveExceptions", removeErrors);
        out.put("peakOwned", peakHeld); out.put("waitTicks", waitTicks); out.put("sampledWindowTicks", sampledWindowTicks);
        out.put("peakLoadedWithinObservedSet", sampledWindowTicks == 0 ? null : peakLoaded);
        out.put("loadedChunkTicks", sampledWindowTicks == 0 ? null : loadedChunkTicks);
        out.put("entityReadyChunkTicks", sampledWindowTicks == 0 ? null : entityReadyChunkTicks);
        out.put("actualBlockChunkTicks", sampledWindowTicks == 0 ? null : blockChunkTicks);
        out.put("actualParticipantPostsInObservedSet", sampledWindowTicks == 0 ? null : observedPosts);
        out.put("certificateReadsStarted", readsStarted); out.put("certificateReadsMissing", readsMissing);
        out.put("certificateReadExceptions", readErrors); out.put("certificateReadsStillPendingAtClose", pendingAtClose);
        out.put("certificatePeakEvidenceSlots", peakEvidence); out.put("certificatePeakInFlight", peakPending);
        out.put("lastCertificateWait", lastCertificateWait); out.put("lastWindowState", stateText());
        out.put("externalReadyWindowTicks", externalReadyTicks); out.put("mixedReadyWindowTicks", mixedReadyTicks);
        out.put("fullyOwnedReadyWindowTicks", ownedReadyTicks);
        out.put("fullyOwnedReadyWindowTicksWithoutPlayersInDimension", ownedReadyTicksWithoutPlayers);
        out.put("actualParticipantPostsOwnedChunksWithoutPlayersInDimension", ownedPostsWithoutPlayers);
        out.put("reconcileNs", reconcileNs);
        out.put("requestReadiness", readiness.summary());
        return out;
    }

    private void report(WaveMetrics m, long tick, String event, Chunk c, Object owned, Object loaded, Object ready, Integer block, Integer posts) {
        m.row(WaveMetrics.File.CHUNKS, tick, dimension, event, c == null ? null : c.x(), c == null ? null : c.z(),
                owned, loaded, ready, block, posts, owner, null, null, null, null, null, null);
    }

    static Chunk chunk(BlockPos p) { return new Chunk(p.getX() >> 4, p.getZ() >> 4); }
    private static ChunkPos pos(Chunk c) { return new ChunkPos(c.x(), c.z()); }
    private static List<Chunk> sorted(Set<Chunk> chunks) {
        var result = new ArrayList<>(chunks);
        result.sort(ORDER);
        return result;
    }
    private static String location(Chunk c) { return c.x() + "," + c.z(); }
}
