package su.tactics.tsubiters.waves;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongFunction;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.Biter;
import su.tactics.tsubiters.BiterTier;
import su.tactics.tsubiters.api.MarchAlgorithm;
import su.tactics.tsubiters.HordeMarchChunks;
import su.tactics.tsubiters.HordeMarchChunks.Chunk;
import su.tactics.tsubiters.HordeMarchChunks.March;
import su.tactics.tsubiters.NavigationConfig;
import su.tactics.tsubiters.NavigationConfig.GroupRoutePlanner;
import su.tactics.tsubiters.NavigationConfig.WaveBreachSettings;
import su.tactics.tsubiters.TSUBiters;
import su.tactics.tsubiters.route.FlatGroupRoute;
import su.tactics.tsubiters.route.FlatGroupRoute.Cell;
import static su.tactics.tsubiters.waves.WaveCosts.Check;
import static su.tactics.tsubiters.waves.WaveMetrics.File;
import static su.tactics.tsubiters.waves.WaveMetrics.Kind;
import static su.tactics.tsubiters.waves.WaveMetrics.NOT_APPLICABLE;
import static su.tactics.tsubiters.waves.WaveMetrics.observed;
import static su.tactics.tsubiters.waves.LocalPathTrace.Stage;
import static su.tactics.tsubiters.waves.LocalPathTrace.causes;
import static su.tactics.tsubiters.waves.GroupDecisionTrace.Status;
import static su.tactics.tsubiters.waves.GroupDecisionTrace.RouteWork;

/** A bounded experiment in one dimension. Everything here runs on the server thread except the metrics sink. */
final class WaveRun {
    enum Outcome { IN_FLIGHT, ARRIVED, DEAD, LOST, ABORTED, CLEARED }
    enum Phase { MARCH, DEPLOY }
    private static final double LEG_RADIUS = .95;
    private static final int WINDOW_WAIT_LIMIT = 180, NO_POST_LIMIT = 80, RETRY = 8, WARMUP = 95;
    private static final int DEPLOY_ASSIGNMENTS_PER_TICK = 16;
    private static final String DEPLOY_POSITION = "DEPLOY_POSITION_REACHED", DEPLOY_COMBAT = "DEPLOY_COMBAT",
            DEPLOY_MACHINE = "DEPLOY_MACHINE";
    private static final float LOCAL_RANGE = 12;
    private static final int FINDER_NODES = 192, FINDER_ACCURACY = 0;
    private static final int TARGET_CLEARANCE = 1;

    final UUID id = UUID.randomUUID();
    final ServerLevel level;
    final long activeStart;
    final Vec3 target;
    final BlockPos origin, targetBlock;
    WaveRules.Schedule schedule;
    private final SurfaceBirth birth;
    private long partialWindowTicks;
    final WaveMetrics metrics;
    private final LocalPathTrace trace;
    final MarchWindow window;
    final FlatTerrain terrain;
    private final LocalSweep<net.minecraft.world.level.chunk.LevelChunk, BlockState> flowTerrain;
    final List<Group> groups = new ArrayList<>();
    final Map<UUID, Actor> actors = new LinkedHashMap<>();
    final WaveOwnership ledger;
    final RaidController raid = new RaidController(this);
    final int size;
    private final int deadlineTicks;
    private final List<Cell> seats;
    private final boolean mixed;

    // Keep a SMALL scout at the common trail origin. Place the scarce widest bodies first.
    static BiterTier mixedTier(int index) {
        if (index<0 || index>=50) throw new IllegalArgumentException("mixed slot");
        if (index==0 || index>20) return BiterTier.SMALL;
        return index<=2 ? BiterTier.BEHEMOTH : index<=8 ? BiterTier.BIG : BiterTier.MEDIUM;
    }
    private final GroupRoutePlanner groupRoutePlanner;
    private final NavigationConfig.MarchSettings march = NavigationConfig.marchSettings();
    private final NavigationConfig.Corrections corrections=NavigationConfig.corrections();
    private final SwarmRecovery swarmRecovery=new SwarmRecovery(corrections);
    private final MarchAlgorithms algorithms;
    private final WaveBreachSettings breachSettings;
    private final boolean collectiveBreach;
    private int collectiveReviews;
    private Group collectiveWorker;
    private final Set<ResourceLocation> breachMaterials;
    private Actor breachWorker;
    private int breachReviews;
    private final PathFinder finder;
    private final March staging;
    private final Set<Chunk> stagingCentres;
    private long activeEnd = Long.MIN_VALUE;
    private long windowWaitingSince = Long.MIN_VALUE;
    private long afterSamples;
    private String endReason;
    private int nowSearches, deployAssignments, skipped, canceled;
    private long monitorNs, chunkObservationNs;
    private boolean closed;

    WaveRun(ServerLevel level, WaveOwnership ledger, BlockPos origin, Vec3 target, int count, int size,
            int interval, long orderTick, long activeStart, WaveMetrics.Mode mode, HordeMarchChunks.Mode chunkMode,
            GroupRoutePlanner groupRoutePlanner, Path root, List<WaveMetrics.Sample> baseline, LocalPathTrace.Address selection,
            Waves.OrderMode orderMode, MarchAlgorithms algorithms) {
        this.level = level;
        this.algorithms = algorithms;
        this.groupRoutePlanner = groupRoutePlanner;
        boolean surface = orderMode != Waves.OrderMode.FLAT;
        mixed = orderMode==Waves.OrderMode.MIXED;
        if (mixed && size!=50) throw new IllegalArgumentException("mixed wave requires 50 slots");
        // A flat 2x2 breach must never become permission to remove a slope or its support.
        breachSettings = surface ? new WaveBreachSettings(false, 0, 3, 40, List.of()) : NavigationConfig.waveBreachSettings();
        collectiveBreach = !surface && NavigationConfig.waveGroupBreachEnabled();
        breachMaterials = breachSettings.blocks().stream().map(ResourceLocation::parse).collect(java.util.stream.Collectors.toUnmodifiableSet());
        this.ledger = ledger;
        this.origin = origin;
        this.target = target;
        this.targetBlock = BlockPos.containing(target);
        this.size = size;
        this.activeStart = activeStart;
        if (level.getDifficulty() == Difficulty.PEACEFUL) throw new IllegalArgumentException("waves are unavailable in Peaceful");
        if (origin.getY() <= level.getMinBuildHeight() || origin.getY() + 1 >= level.getMaxBuildHeight()
                || targetBlock.getY() <= level.getMinBuildHeight() || targetBlock.getY() + 1 >= level.getMaxBuildHeight())
            throw new IllegalArgumentException("start or goal outside build height");
        if (!surface && (origin.getY() != targetBlock.getY() || Math.abs(target.y - origin.getY()) > .40))
            throw new IllegalArgumentException("flat march requires the same Y; use waves surface for natural terrain");
        if (surface && Math.abs(target.y - targetBlock.getY()) > LocalSweep.CONTACT_EPS)
            throw new IllegalArgumentException("surface target must be standing on a whole block");
        if (!level.getWorldBorder().isWithinBounds(origin) || !level.getWorldBorder().isWithinBounds(targetBlock))
            throw new IllegalArgumentException("start and target must be inside the world border");
        schedule = new WaveRules.Schedule(count, size, interval, orderTick, surface);
        var bounds = surface ? WaveRules.Box.surface(FlatTerrain.cell(origin), FlatTerrain.cell(targetBlock))
                : WaveRules.Box.between(FlatTerrain.cell(origin), FlatTerrain.cell(targetBlock));
        terrain = new FlatTerrain(level, bounds, origin.getY(), surface);
        deadlineTicks = surface ? WaveJourney.timeout(origin, targetBlock) : WaveRules.WAVE_TIMEOUT;
        var startCheck = surface ? terrain.seat(origin) : FlatTerrain.Check.OK;
        boolean deferred = SurfaceBirth.defer(mixed || orderMode == Waves.OrderMode.SURFACE,
                chunkMode == HordeMarchChunks.Mode.PHYSICAL_WITHOUT_PLAYERS, startCheck.name());
        if (startCheck != FlatTerrain.Check.OK && !deferred)
            throw new IllegalArgumentException("surface start refused: " + startCheck
                    + "; needs ticking, clear ground at the exact feet Y");
        birth = deferred ? new SurfaceBirth(orderTick, WINDOW_WAIT_LIMIT) : null;
        if ((mixed || orderMode == Waves.OrderMode.SURFACE) && terrain.seat(targetBlock) != FlatTerrain.Check.OK)
            throw new IllegalArgumentException("stand on open dry ground at the goal");
        finder = new PathFinder(newEvaluator(), FINDER_NODES);
        window = new MarchWindow(level, id, chunkMode);
        flowTerrain = surface ? null : WaveFlowTerrain.live(level, terrain, window);
        staging = new March(window.dimension, id);
        var centres = new HashSet<Chunk>();
        seats = mixed ? WaveRules.mixedSeats(FlatTerrain.cell(origin)) : WaveRules.spawnSeats(FlatTerrain.cell(origin), surface, size);
        // Stage the actual candidate centres, not the route or a larger area for dense seats.
        for (Cell c : seats) centres.add(new Chunk(c.x() >> 4, c.z() >> 4));
        stagingCentres = Set.copyOf(centres);
        metrics = new WaveMetrics(mode, root.resolve(id.toString()), Map.ofEntries(
                Map.entry("runId", id.toString()), Map.entry("navigationMode", "GROUP_LEADER_TRAIL_NATIVE_FINDER_SWEPT_LOCAL_RECOVERY"),
                Map.entry("localFlow", 1), Map.entry("orderMode", orderMode.name()),
                Map.entry("telemetry", mode.name()), Map.entry("chunkMode", chunkMode.name()), Map.entry("dimension", window.dimension),
                Map.entry("originBlock", List.of(origin.getX(), origin.getY(), origin.getZ())),
                Map.entry("frozenPlayerTarget", List.of(target.x, target.y, target.z)), Map.entry("orderedTick", orderTick),
                Map.entry("firstActiveTick", activeStart), Map.entry("plannedWaves", count), Map.entry("size", size),
                Map.entry("groupDecisionTrace", 1), surface ? Map.entry("surface_route_planner", "SURFACE_ASTAR")
                        : Map.entry("group_route_planner", groupRoutePlanner.name()),
                Map.entry("surface_algorithm_at_order", surface ? algorithms.configured().toString() : "flat"),
                Map.entry("march_speed",march.speed()), Map.entry("catch_up_speed",march.catchUpSpeed()),
                Map.entry("swarm_corrections",Map.of("micro",corrections.micro(),"local",corrections.local(),"tail",corrections.tail())),
                Map.entry("wave_group_breach", collectiveBreach),
                Map.entry("wave_breach", Map.of("enabled", breachSettings.enabled(), "chance_percent", breachSettings.chancePercent(),
                        "failed_attempts", breachSettings.failedAttempts(), "no_progress_ticks", breachSettings.noProgressTicks(),
                        "blocks", breachSettings.blocks())),
                Map.entry("pathDetail", Map.of("selectedRemaining", selection == null ? NOT_APPLICABLE : selection,
                        "pathNodesMax", LocalPathTrace.NODE_DETAIL_LIMIT, "fullNewArrivalChecksMax", LocalPathTrace.NEW_ARRIVAL_DETAIL_LIMIT,
                        "fullSelectedRemainingChecksMax", LocalPathTrace.ADDRESSED_REMAINING_LIMIT)),
                Map.entry("intervalServerTicks", interval), Map.entry("arrivalRadiusBlocks", WaveRules.ARRIVAL_RADIUS),
                Map.entry("mapBoxXzWidthDepth", List.of(bounds.x(), bounds.z(), bounds.width(), bounds.depth())),
                Map.entry("limits", Map.of("held", WaveRules.MAX_TICKETS, "newTicketsPerTick", WaveRules.ADDS_PER_TICK,
                        "localFindersPerTick", WaveRules.SEARCHES_PER_TICK, "finderVisitedLimit", FINDER_NODES, "waveTimeout", deadlineTicks,
                        "activeMobs", WaveRules.maxActiveMobs(surface), "activeWaves", WaveRules.MAX_ACTIVE_WAVES,
                        "baselineEachSide", WaveRules.BASELINE, "maxRebuildsPerWave", WaveRules.MAX_REBUILDS)),
                Map.entry("wallStartUtc", java.time.Instant.now().toString()), Map.entry("tickBoundary", "MinecraftServer.tickTimesNanos entry at ServerTickEvent.Post")),
                new WaveMetrics.Series(id, window.dimension));
        trace = new LocalPathTrace(metrics, selection);
        for (var sample : baseline) metrics.tick(WaveMetrics.Phase.BEFORE, sample, 0, null);
        metrics.activate();
        ledger.begin(id);
        event(orderTick, 0, null, "ORDER", (deferred ? "first wave waiting for staging: " + startCheck
                : "first wave attempted in command") + "; fixed destination " + orderMode);
    }

    private static WalkNodeEvaluator newEvaluator() {
        var evaluator = new WalkNodeEvaluator();
        evaluator.setCanPassDoors(true);
        return evaluator;
    }

    String first(long tick) {
        if (schedule.due(tick) != 1) throw new IllegalStateException("first wave schedule");
        String error = spawn(tick, 1);
        if (error != null) {
            stopFuture(tick);
            finishMarch(tick, "FIRST_WAVE_REFUSED");
        }
        return error;
    }

    boolean birthPending() { return birth != null && birth.pending(); }

    private void stepBirth(long tick) {
        var demand = Map.of(staging, stagingCentres);
        var result = birth.step(tick, () -> {
            if (!level.getServer().tickRateManager().runsNormally())
                return new SurfaceBirth.Probe(false, "GAMEPLAY_FROZEN");
            // No partial windows before birth: the whole staging area must actually tick.
            var view = window.reconcile(demand, metrics, tick);
            return new SurfaceBirth.Probe(view.ready(), window.stateText());
        }, () -> {
            var check = terrain.seat(origin);
            if (check != FlatTerrain.Check.OK) return "ORIGIN_" + check;
            var allowed = window.covered(demand);
            if (allowed.isEmpty()) return "STAGING_COVERAGE_LOST";
            schedule = new WaveRules.Schedule(schedule.count, size, schedule.interval, tick, terrain.isSurface());
            if (schedule.due(tick) != 1) throw new IllegalStateException("deferred first wave schedule");
            return spawn(tick, 1, allowed);
        });
        if (result.state() == SurfaceBirth.State.REFUSED) {
            event(tick, 0, null, "FIRST_BIRTH_REFUSED", result.detail());
            abort(tick, "FIRST_BIRTH_" + result.detail());
        } else if (result.state() == SurfaceBirth.State.BORN) {
            // The same window retains overlapping tickets through next tick's demand change.
            event(tick, 1, null, "FIRST_BIRTH_READY", result.detail());
        }
    }

    private String spawn(long tick, int number) { return spawn(tick, number, null); }

    private String spawn(long tick, int number, Set<Chunk> birthWindow) {
        Group group = new Group(number, tick, new March(window.dimension, UUID.randomUUID()));
        groups.add(group);
        metrics.waveAllocated(number);
        if (!WaveRules.canSpawn(activeWaves(), inFlight(), size, terrain.isSurface()))
            return skip(group, tick, "CONCURRENCY_LIMIT");
        if (level.getDifficulty() == Difficulty.PEACEFUL) return skip(group, tick, "PEACEFUL");
        if (terrain.isSurface()) {
            group.journey = new JourneyRoute(level, terrain, targetBlock);
            try { group.driver = algorithms.create(algorithms.configured()); }
            catch (IllegalArgumentException ex) { return skip(group,tick,"ALGORITHM_FACTORY_FAILED"); }
        }
        if (!initialRoute(metrics, group, tick, req -> route(group, FlatTerrain.cell(origin), tick, false, req)))
            return skip(group, tick, "ROUTE_" + group.routeStatus);
        int firstCursor = WaveFlow.firstCursor(group.trail);
        BlockPos firstLeg = waypoint(group, firstCursor);
        if (birthWindow != null) {
            var from = Vec3.atBottomCenterOf(origin);
            var to = Vec3.atBottomCenterOf(firstLeg);
            var world = new SurfaceWorld(level, terrain.bounds, birthWindow, true, null);
            var check = SurfaceSweep.span(world, .5, SurfaceSweep.SMALL_HEIGHT, from, to, null, -1, -1);
            if (check != FlatTerrain.Check.OK) return skip(group, tick, "FIRST_SURFACE_SPAN_" + check);
        }
        var candidates = new ArrayList<Biter>(size);
        for (Cell c : seats) {
            if (candidates.size() == size) break;
            var tier = mixed ? mixedTier(candidates.size()) : BiterTier.SMALL;
            BlockPos feet = terrain.at(c);
            if (feet == null || Math.abs(feet.getY() - origin.getY()) > 2 || !safeSeat(group, feet,tier.width(),tier.height())) continue;
            Vec3 seat = Vec3.atBottomCenterOf(feet);
            if (!seatInRange(seat, target, firstLeg)) continue;
            var mob = TSUBiters.type(tier).create(level);
            if (mob == null || !(mob.getNavigation() instanceof MarchNavigation)) return skip(group, tick, tier.name()+"_CREATE_REFUSED");
            // Initial placement of a new, unregistered entity, never a movement operation during march.
            mob.moveTo(seat.x, seat.y, seat.z, 0, 0);
            if (!safe(group, mob) || candidates.stream().anyMatch(other -> spawnBoxesIntersect(group, other, mob))) continue;
            candidates.add(mob);
        }
        if (candidates.size() != size) return skip(group, tick, "SAFE_ENTITY_TICKING_SEATS_" + candidates.size() + "_OF_" + size);
        var spawned = new ArrayList<Actor>();
        try {
            for (var mob : candidates) {
                if (!safeSeat(group, mob.blockPosition(),mob.getBbWidth(),mob.getBbHeight()) || !safe(group, mob))
                    return rollback(tick, group, spawned, "SEAT_CHANGED");
                WaveOwnership.tag(mob, id, number);
                mob.waveMarch(true, terrain.isSurface());
                if (!level.addFreshEntity(mob) || mob.isRemoved() || level.getEntity(mob.getUUID()) != mob) {
                    if (!mob.isRemoved() && level.getEntity(mob.getUUID()) == mob) mob.discard();
                    return rollback(tick, group, spawned, "ADD_ENTITY_REFUSED");
                }
                var actor = new Actor(mob, group, tick);
                actor.cursor = firstCursor;
                actor.nextRequestReason = "FORWARD_FROM_SEAT";
                spawned.add(actor);
                ledger.add(mob, number);
                actors.put(actor.id, actor);
                group.members.add(actor);
                event(tick, number, actor.id, "SPAWN", mixed ? mixedTier(spawned.size()-1).name() : "SMALL");
                actorRow(actor, tick, "SPAWN");
                memberState(actor, tick, "SPAWN", 0);
            }
        } catch (RuntimeException e) {
            rollback(tick, group, spawned, "SPAWN_EXCEPTION");
            throw e;
        }
        group.leader = group.members.getFirst();
        event(tick, number, group.leader.id, "LEADER_SELECTED", "initial");
        waveRow(group, tick, "BORN", null);
        return null;
    }

    static boolean seatInRange(Vec3 seat, Vec3 target, BlockPos firstLeg) {
        return seat.distanceToSqr(target) > 9 && WaveRules.inReachOfFirstLeg(seat, firstLeg, LOCAL_RANGE);
    }

    private boolean safeSeat(Group group, BlockPos cell, float width, float height) {
        long start = System.nanoTime();
        try { return terrain.seat(cell,width,height) == FlatTerrain.Check.OK; }
        finally { group.costs.add(Check.SPAWN_SEAT, System.nanoTime() - start); }
    }

    private static boolean spawnBoxesIntersect(Group group, Biter a, Biter b) {
        var first = a.getBoundingBox();
        var second = b.getBoundingBox();
        long start = System.nanoTime();
        try { return first.intersects(second); }
        finally { group.costs.add(Check.SPAWN_CANDIDATE_AABB, System.nanoTime() - start); }
    }

    private boolean safe(Group group, Biter mob) {
        var box = mob.getBoundingBox();
        var pos = mob.blockPosition();
        // Both collision search padding and entity lookup stay in pre-observed FULL chunks.
        for (int x = (pos.getX() - 2) >> 4; x <= (pos.getX() + 2) >> 4; x++)
            for (int z = (pos.getZ() - 2) >> 4; z <= (pos.getZ() + 2) >> 4; z++)
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
        if (!level.getWorldBorder().isWithinBounds(box)) return false;
        long start = System.nanoTime();
        try { if (!level.noCollision(mob, box)) return false; }
        finally { group.costs.add(Check.SPAWN_NO_COLLISION, System.nanoTime() - start); }
        start = System.nanoTime();
        try { return level.getEntities(mob, box, e -> !e.isRemoved()).isEmpty(); }
        finally { group.costs.add(Check.SPAWN_ENTITY_OVERLAP, System.nanoTime() - start); }
    }

    private String rollback(long tick, Group group, List<Actor> spawned, String reason) {
        for (var a : spawned) {
            a.clearInProgress = true;
            try {
                if (ledger.owns(a.mob)) a.mob.discard();
            } catch (RuntimeException error) {
                org.slf4j.LoggerFactory.getLogger("tsubiters.waves").error("Spawn rollback callback failed for {}", a.id, error);
            } finally {
                a.clearInProgress = false;
            }
            a.removedByClear = a.mob.isRemoved();
            if (a.removedByClear) ledger.resolved(a.mob);
            end(a, a.removedByClear ? Outcome.CLEARED : Outcome.ABORTED, tick,
                    a.removedByClear ? "SPAWN_ROLLBACK" : "SPAWN_ROLLBACK_REMOVAL_UNCONFIRMED");
        }
        return skip(group, tick, reason);
    }

    private String skip(Group group, long tick, String reason) {
        skipped++;
        group.skip = reason;
        waveRow(group, tick, "SKIPPED", reason);
        event(tick, group.number, null, "SPAWN_REFUSED", reason);
        return reason;
    }

    void step(long tick) {
        if (!active()) return;
        if (level.getServer().getLevel(level.dimension()) != level || level.getDifficulty() == Difficulty.PEACEFUL) {
            abort(tick, "DIMENSION_UNAVAILABLE_OR_PEACEFUL");
            return;
        }
        if (birthPending()) {
            stepBirth(tick);
            return;
        }
        for (var a : actors.values()) if (a.outcome == Outcome.IN_FLIGHT) {
            if (a.mob.isDeadOrDying() || a.mob.getRemovalReason() == Entity.RemovalReason.KILLED) end(a, Outcome.DEAD, tick, "DEATH");
            else if (a.mob.isRemoved() || level.getEntity(a.id) != a.mob || a.mob.level() != level || !ledger.owns(a.mob))
                end(a, Outcome.LOST, tick, "UUID_UNAVAILABLE_OR_OWNERSHIP_CHANGED");
            else if (tick - a.group.born >= deadlineTicks) end(a, Outcome.ABORTED, tick, "WAVE_TIMEOUT");
            else if (a.group.journey == null && fresh(a, tick) && a.cursor == a.group.trail.size() - 1 && reached(a, tick))
                end(a, Outcome.ARRIVED, tick, "FIXED_TARGET_REACHED");
        }
        // Resolve death/ownership/deadlines first, then switch the whole surviving group in this PRE.
        for (Group g : groups) if (g.phase == Phase.MARCH && g.journey != null && g.journey.finalSection()) {
            for (Actor a : g.members) if (a.outcome == Outcome.IN_FLIGHT && a.cursor == g.trail.size() - 1
                    && fresh(a, tick) && a.mob.position().equals(a.lastPosition) && reached(a, tick)) {
                startDeploy(g, a, tick);
                break;
            }
        }
        var occupied = new HashMap<March, Set<Chunk>>();
        for (var g : groups) {
            var chunks = new HashSet<Chunk>();
            for (Actor a : g.members) if (a.outcome == Outcome.IN_FLIGHT) chunks.add(MarchWindow.chunk(a.mob.blockPosition()));
            if (!chunks.isEmpty()) occupied.put(g.id, Set.copyOf(chunks));
        }
        Set<Chunk> activeCoverage = Set.of();
        if (schedule.pending() && tick >= schedule.next() - Math.min(WARMUP, schedule.interval - 1)
                && window.mode == HordeMarchChunks.Mode.PHYSICAL_WITHOUT_PLAYERS) {
            // Stage only while the march has its full tail/head window. Staging must not make an
            // already ready active group wait for the source, or compete for a new active window.
            activeCoverage = window.covered(occupied);
            if (occupied.isEmpty() || !activeCoverage.isEmpty()) {
                var occupiedAndStaging = new HashMap<>(occupied);
                occupiedAndStaging.put(staging, stagingCentres);
                if (window.fitsWithHeld(occupiedAndStaging)) occupied = occupiedAndStaging;
            }
        }
        int due = schedule.due(tick);
        if (due != 0 && spawn(tick, due) == null) {
            var g = groups.getLast();
            var chunks = new HashSet<Chunk>();
            for (Actor a : g.members) chunks.add(MarchWindow.chunk(a.mob.blockPosition()));
            occupied.remove(staging);
            occupied.put(g.id, Set.copyOf(chunks));
        } else if (due != 0) occupied.remove(staging);
        var active = new HashMap<>(occupied);
        active.remove(staging);
        var view = terrain.isSurface() ? window.reconcile(occupied, active, metrics, tick)
                                       : window.reconcile(occupied, metrics, tick);
        if (!view.ready() && occupied.containsKey(staging) && !activeCoverage.isEmpty()) {
            var covered = window.covered(active);
            if (!covered.isEmpty()) view = new MarchWindow.View("READY", covered, view.epoch());
        }
        if (terrain.isSurface() && !view.ready()) {
            view = window.movementView(view, active);
            if (view.movable()) partialWindowTicks++;
        }
        // Missing prefetch alone is not a group outage. Local waits still have the wave deadline.
        if (view.movable() || occupied.isEmpty()) windowWaitingSince = Long.MIN_VALUE;
        else if (windowWaitingSince == Long.MIN_VALUE) windowWaitingSince = tick;
        else if (tick - windowWaitingSince >= WINDOW_WAIT_LIMIT) {
            abort(tick, view.state() + "_TIMEOUT");
            return;
        }
        nowSearches = breachReviews = collectiveReviews = deployAssignments = 0;
        // Rotate the first wave serviced so that an earlier group cannot consume a shared per-tick search budget forever.
        int n = groups.size();
        for (int i = 0; i < n; i++) {
            Group g = groups.get((i + Math.floorMod(tick, n)) % n);
            step(g, view, tick);
        }
        if (inFlight() == 0 && !schedule.pending()) finishMarch(tick, endReason == null ? "ORDERS_TERMINAL" : endReason);
    }

    private boolean reached(Actor a, long tick) {
        long gateStart = metrics.full() ? System.nanoTime() : 0;
        String gate = !a.mob.onGround() ? "NOT_GROUNDED"
                : a.mob.distanceToSqr(target) > WaveRules.ARRIVAL_RADIUS * WaveRules.ARRIVAL_RADIUS ? "OUT_OF_RADIUS" : null;
        if (gate != null) {
            if (metrics.full()) {
                long ns = System.nanoTime() - gateStart;
                var audit = metrics.recordingEvents() ? new LocalSweep.Audit(false) : null;
                if (audit != null) audit.fail(gate, null, null, null, null);
                arrivalCheck(a, tick, audit, FlatTerrain.Check.BLOCKED, ns, "GATE");
            }
            return false;
        }
        var audit = trace.begin(Stage.ARRIVAL, a.group.number, a.slot);
        long start = System.nanoTime();
        FlatTerrain.Check check;
        long ns;
        try { check = terrain.arrival(a.mob, target, audit); }
        finally { a.group.costs.add(Check.ARRIVAL, ns = System.nanoTime() - start); }
        long evidence = metrics.enabled() ? arrivalCheck(a, tick, audit, check, ns, "SPAN") : 0;
        if (check == FlatTerrain.Check.OK) a.arrivalCheckId = evidence;
        return check == FlatTerrain.Check.OK;
    }

    private long arrivalCheck(Actor a, long tick, LocalSweep.Audit audit, FlatTerrain.Check check, long ns, String test) {
        var context = audit == null ? Map.<String, Object>of() : checkContext(a, a.group.routeEvent, a.cursor, a.group.trail.size());
        if (audit != null) {
            context.put("target", LocalSweep.xyz(target));
            context.put("test", test);
        }
        return trace.checked(tick, a.scope(), Stage.ARRIVAL, audit, check, ns, 0, 0, 0, context, -1, 0);
    }

    private void step(Group g, MarchWindow.View view, long tick) {
        int live = g.count(Outcome.IN_FLIGHT);
        if (live == 0) return;
        for (Actor a : g.members) if (a.outcome == Outcome.IN_FLIGHT && view.movable() && window.ready(MarchWindow.chunk(a.mob.blockPosition()))) {
            long witness = Math.max(a.postTick, a.readySince);
            if (a.readySince == Long.MIN_VALUE) a.readySince = tick;
            else if (tick - witness >= NO_POST_LIMIT) end(a, Outcome.LOST, tick, "NO_ENTITY_POST_WHILE_READY");
        } else a.readySince = Long.MIN_VALUE;
        if (g.phase == Phase.DEPLOY) {
            if (g.count(Outcome.IN_FLIGHT) != 0) stepDeploy(g, view, tick);
            return;
        }
        for (var a : g.members) if (a.outcome == Outcome.IN_FLIGHT) {
            a.readyForMove = view.movable() && fresh(a, tick) && a.mob.onGround() && !a.mob.isInLiquid()
                    && !a.mob.isPassenger() && window.ready(MarchWindow.chunk(a.mob.blockPosition()));
            if (a.readyForMove && powered(a) && !g.collective.work.working) advance(a, view, tick);
            if (fresh(a, tick)) {
                a.progress = progress(a);
                if (metrics.enabled()) a.progressObserved(tick, "CONTROLLER_PROJECTION");
            }
        }
        if (g.journey != null && view.movable()) g.journey.extend(metrics, g, tick);
        if (g.collective.work.working) {
            sustainCollective(g, view, tick);
            if (tick % 20 == 0) waveRow(g, tick, "SAMPLE", null);
            return;
        }
        double min = Double.POSITIVE_INFINITY, minEarned = Double.POSITIVE_INFINITY, max = 0;
        for (var a : g.members) if (a.outcome == Outcome.IN_FLIGHT) {
            min = Math.min(min, a.progress);
            minEarned = Math.min(minEarned, a.earnedProgress);
            max = Math.max(max, a.progress);
        }
        g.stretch = Math.max(0, max - min);
        g.maxStretch = Math.max(g.maxStretch, g.stretch);
        if (g.stretch > WaveRules.TAIL_GAP) g.tailSpreadTicks++;
        boolean tailHold = view.movable() && spendTailGrace(g, minEarned);
        if (g.driver!=null && g.driver!=g.reported) {
            if (metrics.enabled()) metrics.event(tick,g.scope(),Kind.GROUP_TRIGGER,List.of(),Map.of(
                    "reason","MARCH_ALGORITHM", "algorithm",g.driver.id.toString(),"forced",g.reported!=null));
            g.reported=g.driver;
        }
        if (g.driver != null && g.driver.custom())
            g.driver.begin(g.members.stream().filter(a -> a.outcome==Outcome.IN_FLIGHT && fresh(a,tick) && a.lastPosition!=null)
                    .map(Actor::member).toList());
        var peers = new ArrayList<WaveFlow.Peer>(live);
        for (var a : g.members) if (a.outcome == Outcome.IN_FLIGHT && fresh(a, tick) && a.lastPosition != null)
            peers.add(new WaveFlow.Peer(a.slot, a.lastPosition));
        for (int i = 0; i < g.members.size(); i++) {
            Actor a = g.members.get((i + Math.floorMod(tick, g.members.size())) % g.members.size());
            if (a.outcome != Outcome.IN_FLIGHT) continue;
            a.lagging = max - a.progress > WaveRules.TAIL_GAP * .7;
            String hold = !view.movable() ? view.state() : !fresh(a, tick) ? "WAIT_POST"
                    : !a.mob.onGround() || a.mob.isInLiquid() || a.mob.isPassenger() ? "WAIT_FLAT_GROUND"
                    : !a.readyForMove ? "WAIT_MEMBER_CHUNK" : tailHold && a == g.leader ? "WAIT_TAIL" : a.cursor > nextPublished(g) ? "WAIT_FRONTIER" : null;
            maintain(a, view, tick, hold, peers);
        }
        electLeader(metrics, g, tick);
        if (collectiveBreach && openCollectiveRequest(g, view, tick)) return;
        if (g.collective.retrying(tick, g.revision)) return; // the proven opening gets its N1-checked retries, not another BFS
        updateGroupRequest(metrics, g, tick, view.ready());
        int previousRevision = g.revision;
        if (g.rebuild != null) stepRebuild(metrics, g, tick, view.ready(), view.state(), g.members.stream()
                .anyMatch(a -> a.outcome == Outcome.IN_FLIGHT && a.readyForMove), req -> {
            int anchor = g.frontier;
            event(tick, g.number, null, "ROUTE_REBUILD", g.rebuild);
            ForwardJoin join = (a, next) -> a.readyForMove && goalReady(a, view, next)
                    && terrain.connect(a.mob, terrain.at(next), view.allowed());
            if (g.journey != null) return g.journey.install(metrics, g, g.journey.point(anchor), tick, req, true, join);
            return route(metrics, g, g.trail.get(anchor), targetBlock, tick, true, req, terrain::survey,
                    join, groupRoutePlanner, NativeGroupRoute.MINECRAFT);
        }, (a, cause) -> drop(a, tick, "ROUTE_REVISION", cause));
        if (previousRevision != g.revision) for (var a : g.members) if (a.outcome == Outcome.IN_FLIGHT && a.order == null) {
            // Rebuilding happens after the individual passes. Never consume a permit from the old spine.
            a.mob.getNavigation().stop();
            hold(a, tick, "FLOW_ROUTE_REBASED");
        }
        if (tick % 20 == 0) waveRow(g, tick, "SAMPLE", null);
    }

    private void startDeploy(Group g, Actor initiator, long tick) {
        g.signals = new WaveSignals(level, id, g.number, target);
        long cause = metrics.event(tick, initiator.scope(), Kind.MEMBER_TRIGGER, causes(initiator.arrivalCheckId), Map.of(
                "reason", "DEPLOY_START", "initiator_uuid", initiator.id.toString(), "position", LocalSweep.xyz(initiator.lastPosition),
                "post_tick", initiator.postTick, "tick", tick));
        cancelRebuild(metrics, g, tick, "DEPLOY_START", cause);
        g.proof = null;
        g.proofFresh = false;
        g.beginDeploy(initiator, target, tick, a -> a.mob.position(), a -> {
            // Old route state must not survive even for a member without a fresh POST or ready chunk.
            drop(a, tick, "DEPLOY_START", 0);
            discardSearch(a, tick, "DEPLOY_START", 0);
            closeRecovery(metrics, a, tick, "DEPLOY_START", 0);
            a.recovery.clear();
            a.surfaceJoin = null;
            a.surfaceLandingSince = WaveRecovery.NEVER;
            a.bypass.finish();
            a.mob.beginWaveDeploy();
            raid.join(a, tick);
        });
    }

    private void stepDeploy(Group g, MarchWindow.View view, long tick) {
        g.signals.refresh(tick);
        int count = g.members.size(), first = g.nextDeployMember;
        for (int i = 0; i < count; ++i) {
            int index = (first + i) % count;
            Actor a = g.members.get(index);
            if (a.outcome != Outcome.IN_FLIGHT) continue;
            var d = a.deployment;
            Vec3 pose = a.mob.position();
            // Retain a bearing between samples, rather than rescoring every signal on every MOVE.
            if (d.focus == null || g.signals.sampledAt(tick)) {
                var choice = g.signals.choose(pose);
                d.select(choice.focus(), choice.priority(), choice.kind(), tick);
            }
            Chunk chunk = MarchWindow.chunk(a.mob.blockPosition());
            a.readyForMove = view.movable() && view.allowed().contains(chunk) && window.ready(chunk)
                    && fresh(a, tick) && pose.equals(a.lastPosition) && a.mob.onGround()
                    && !a.mob.isInLiquid() && !a.mob.isPassenger();
            if (!a.readyForMove) {
                hold(a, tick, "WAIT_DEPLOY_READINESS");
                continue;
            }
            if (raid.breaching(a)) {
                hold(a, tick, "DEPLOY_BREACH");
                continue;
            }
            // All spans for this member share the same live read-only ready window and real body.
            var world = new SurfaceWorld(level, terrain.bounds, view.allowed(), true, a.mob);
            float width = a.mob.getBbWidth(), height = a.mob.getBbHeight();
            var sweep = deploySweep(a, world, width / 2.0, height);
            if (d.confirmed(g.deploy, pose, tick, sweep)) {
                long witness = metrics.event(tick, a.scope(), Kind.MEMBER_TRIGGER, causes(d.assignment), Map.of(
                        "reason", DEPLOY_POSITION, "position", LocalSweep.xyz(pose), "goal", LocalSweep.xyz(d.goal),
                        "post_tick", a.postTick, "moved_post_tick", d.movedTick, "consumed_posts", d.drives));
                end(a, Outcome.ARRIVED, tick, DEPLOY_POSITION, witness);
                continue;
            }
            if (!powered(a)) {
                hold(a, tick, "WAIT_DEPLOY_POWER");
                continue;
            }
            if (d.stalled >= WaveRules.STUCK_TICKS) {
                a.stuck++;
                d.replace(tick);
            }
            if (d.goal == null) {
                if (tick >= d.retry && deployAssignments < DEPLOY_ASSIGNMENTS_PER_TICK) {
                    ++deployAssignments;
                    g.nextDeployMember = (index + 1) % count;
                    d.retry = tick + RETRY;
                    // Prefer a free contact over a distant seat. Keep probes inside the rotating
                    // assignment budget; a blocked approach must not pin this member forever.
                    if (d.flankTicks < WaveRules.STUCK_TICKS && driveFlank(a,world,pose,width,height,tick,sweep)) {
                        d.flankTicks++;
                        d.retry = tick+1;
                        continue;
                    }
                    Vec3 goal = g.deploy.assignChecked(a.slot, pose, d.focus,
                            p -> p.equals(d.rejected) ? FlatTerrain.Check.PATH_CHANGED : WaveDeploy.check(pose, p, sweep));
                    if (goal != null) {
                        d.goal = goal;
                        d.assignment = metrics.event(tick, a.scope(), Kind.MEMBER_TRIGGER, List.of(), Map.of(
                                "reason", "DEPLOY_ASSIGN", "tick", tick, "position", LocalSweep.xyz(pose),
                                "goal", LocalSweep.xyz(goal), "focus", LocalSweep.xyz(d.focus), "priority", d.priority, "kind", d.kind));
                    } else if (driveContact(a, pose, width, height, tick, sweep)
                            || driveInward(a, world, pose, width, height, tick)) {
                        d.retry = tick + 1; // Recheck the next actual POST, never an imagined arrival on the shelf.
                        continue;
                    }
                }
                if (d.goal == null) {
                    hold(a, tick, "WAIT_DEPLOY_ASSIGN");
                    continue;
                }
            }
            Vec3 aim = g.deploy.aim(pose, d.goal);
            var check = aim == null || pose.distanceToSqr(aim) <= 1e-8
                    ? FlatTerrain.Check.PATH_CHANGED : WaveDeploy.check(pose, aim, sweep);
            if (check != FlatTerrain.Check.OK) {
                if (check == FlatTerrain.Check.HEIGHT && driveInward(a, world, pose, width, height, tick)) continue;
                d.refused(tick);
                hold(a, tick, "WAIT_DEPLOY_CLEAR");
                continue;
            }
            d.denials = 0;
            d.permit = new MarchNavigation.FlowStep(pose, aim, width, height, .90, tick);
            ((MarchNavigation) a.mob.getNavigation()).authorize(d.permit);
            a.reason = "DEPLOY_MOVE";
            a.mob.wavePause(false);
        }
        if (tick % 20 == 0) waveRow(g, tick, "SAMPLE", null);
    }

    private boolean driveFlank(Actor a, SurfaceWorld world, Vec3 pose, float width, float height, long tick, WaveFlow.Sweep sweep) {
        Vec3[] step = new Vec3[1];
        var goal = raid.flank(a,tick,p -> {
            if (world.edgeBody(width/2.,p.y,p.y+height,p,p)!=FlatTerrain.Check.OK) return false;
            step[0] = flankStep(pose,p,sweep);
            return step[0]!=null;
        });
        if (goal==null) return false;
        var aim = a.group.deploy.aim(pose,step[0]);
        if (aim.distanceToSqr(pose)<=1e-8) return false;
        if (a.deployment.flankTicks==0) metrics.event(tick,a.scope(),Kind.MEMBER_TRIGGER,List.of(),Map.of(
                "reason","DEPLOY_FLANK", "position",LocalSweep.xyz(pose),"goal",LocalSweep.xyz(goal)));
        ((MarchNavigation)a.mob.getNavigation()).authorize(new MarchNavigation.FlowStep(pose,aim,width,height,.90,tick));
        a.reason = "DEPLOY_FLANK";
        a.mob.wavePause(false);
        return true;
    }

    // The lip may be at either end. Require a fully checked approach in both cases;
    // only its first leg is permitted, and never an interpolated mid-air height.
    static Vec3 flankStep(Vec3 from, Vec3 goal, WaveFlow.Sweep sweep) {
        if (from.y==goal.y) return WaveDeploy.clear(from,goal,sweep) ? goal : null;
        if (from.y!=goal.y+1) return null;
        double length = Math.hypot(goal.x-from.x,goal.z-from.z);
        if (length<=2) return sweep.path(from,goal).check()==FlatTerrain.Check.OK ? goal : null;
        var edge = new Vec3(goal.x,from.y,goal.z).lerp(from,1.8/length);
        if (WaveDeploy.clear(from,edge,sweep) && sweep.path(edge,goal).check()==FlatTerrain.Check.OK) return edge;
        var landing = new Vec3(from.x,goal.y,from.z).lerp(goal,1.8/length);
        return sweep.path(from,landing).check()==FlatTerrain.Check.OK && WaveDeploy.clear(landing,goal,sweep) ? landing : null;
    }

    private boolean driveContact(Actor a, Vec3 pose, float width, float height, long tick, WaveFlow.Sweep sweep) {
        var aim = raid.contactAim(a,tick);
        if (aim == null || WaveDeploy.check(pose,aim,sweep) != FlatTerrain.Check.OK) return false;
        // As with edge recentering this permit must not prove a deployment seat.
        var step = new MarchNavigation.FlowStep(pose,aim,width,height,.90,tick);
        ((MarchNavigation)a.mob.getNavigation()).authorize(step);
        a.reason = "DEPLOY_APPROACH_MACHINE";
        a.mob.wavePause(false);
        return true;
    }

    private boolean driveInward(Actor a, SurfaceWorld world, Vec3 pose, float width, float height, long tick) {
        var step = a.deployment.inward(world, pose, width, height, tick);
        if (step == null) return false;
        ((MarchNavigation) a.mob.getNavigation()).authorize(step);
        a.reason = "DEPLOY_EDGE_INWARD";
        a.mob.wavePause(false);
        return true;
    }

    private WaveFlow.Sweep deploySweep(Actor a, SurfaceWorld world, double half, double height) {
        return points -> {
            long start = System.nanoTime();
            try {
                for (int i = 1; i < points.length; ++i) {
                    var check = SurfaceSweep.span(world, half, height, points[i - 1], points[i], null, i - 1, i);
                    if (check != FlatTerrain.Check.OK) return new WaveFlow.Result(check, null);
                }
                return new WaveFlow.Result(FlatTerrain.Check.OK, null);
            } finally {
                a.group.flowSweeps++;
                a.group.flowSweepNs += System.nanoTime() - start;
            }
        };
    }

    // Called synchronously after the controller's budgeted personal LOS check and NeoForge acceptance.
    boolean deployCombat(Actor a, Player target, long tick) {
        var mob = a.mob;
        if (a.outcome != Outcome.IN_FLIGHT || a.deployment == null || !mob.waveRaid()
                || !mob.waveMarching() || !mob.isAlive() || !ledger.owns(mob) || level.getEntity(a.id) != mob
                || mob.waveRaidTarget() != target || !target.isAlive() || target.isRemoved() || target.level() != level) return false;
        long witness = metrics.event(tick, a.scope(), Kind.MEMBER_TRIGGER, List.of(), Map.of(
                "reason", DEPLOY_COMBAT, "position", LocalSweep.xyz(mob.position()),
                "basis", "RAID_PERSONAL_SIGHT_ACCEPTED"));
        end(a, Outcome.ARRIVED, tick, DEPLOY_COMBAT, witness);
        return true;
    }

    // Called at the physical start of a reserved machine swing, after threat selection and live contact.
    boolean deployMachine(Actor a, RaidSites.Site site, long tick) {
        var mob = a.mob;
        if (site.obstacle() || site.retired() || a.outcome != Outcome.IN_FLIGHT || a.deployment == null
                || !a.readyForMove || !fresh(a, tick) || !mob.waveRaid() || !mob.waveMarching() || !mob.isAlive()
                || mob.getTarget() != null || !ledger.owns(mob) || level.getEntity(a.id) != mob) return false;
        var pos = site.pos();
        long witness = metrics.event(tick, a.scope(), Kind.MEMBER_TRIGGER, List.of(), Map.of(
                "reason", DEPLOY_MACHINE, "position", LocalSweep.xyz(mob.position()),
                "site", List.of(pos.getX(), pos.getY(), pos.getZ()), "post_tick", a.postTick,
                "basis", "RAID_PHYSICAL_CONTACT"));
        end(a, Outcome.ARRIVED, tick, DEPLOY_MACHINE, witness);
        return true;
    }

    // Native world boundaries are supplied by step/spawn; the pending gates, routing and state changes
    // below are the same methods exercised offline, with a deterministic captured grid instead of Level.
    @FunctionalInterface interface RevisionDrop { long drop(Actor a, long decision); }
    @FunctionalInterface interface ForwardJoin { boolean permits(Actor a, Cell next); }

    static int nextPublished(Group g) { return Math.min(g.trail.size() - 1, g.frontier + 1); }

    static boolean spendTailGrace(Group g, double tail) {
        if (g.leader == null || g.leader.outcome != Outcome.IN_FLIGHT || !g.leader.readyForMove || g.leader.recovery.active()
                || g.leader.earnedProgress - tail <= WaveRules.TAIL_GAP || g.tailGrace >= WaveRecovery.TAIL_GRACE) return false;
        g.tailGrace++;
        return true;
    }

    static void electLeader(WaveMetrics metrics, Group g, long tick) {
        Actor old = g.leader;
        boolean vacancy = old == null || old.outcome != Outcome.IN_FLIGHT;
        if (!vacancy && !(old.recovery.active() && (old.recovery.stationary(old.postTick)
                || old.readyForMove && old.postTick == tick - 1 && (old.flow.powerHold || old.flow.sampled == old.postTick
                    && old.flow.stalled >= WaveRules.STUCK_TICKS)
                || tick - old.recovery.started >= RETRY && (old.recovery.exhausted || old.recovery.tried.size() >= 2)))) return;
        Actor next = null;
        for (Actor a : g.members) {
            if (a == old || a.outcome != Outcome.IN_FLIGHT || !a.readyForMove || a.postTick != tick - 1
                    || a.recovery.authorized != tick || !(a.recovery.advancing(a.postTick)
                        || a.flow.sampled == a.postTick && a.flow.forwardRun >= WaveRecovery.FORWARD_SAMPLES)
                    || a.order != null && a.order.approach
                    || !vacancy && a.earnedProgress <= old.earnedProgress + .20) continue;
            if (next == null || a.earnedProgress > next.earnedProgress || a.earnedProgress == next.earnedProgress && a.slot < next.slot) next = a;
        }
        if (next == null) {
            if (vacancy && old != null) { g.vacatedLeader = old; g.leader = null; }
            return;
        }
        Actor previous = old == null ? g.vacatedLeader : old;
        g.leader = next;
        g.vacatedLeader = null;
        g.leaderChanges++;
        String cause = vacancy ? "VACANCY" : "RECOVERING_LEADER";
        metrics.event(tick, g.scope(), Kind.GROUP_TRIGGER, causes(previous == null ? 0 : previous.recovery.cause),
                Map.of("reason", "LEADER_CHANGED", "basis", cause, "previous_leader_uuid", observed(previous == null ? null : previous.id),
                        "leader_uuid", next.id, "leader_post_tick", next.postTick, "revision", g.revision,
                        "frontier_cursor", g.frontier, "progress_blocks", next.earnedProgress));
        if (metrics.enabled()) metrics.row(File.EVENTS, tick, g.number, next.id, "LEADER_CHANGED", previous == null ? "none" : previous.id);
    }

    record Proof(int revision, int sector, String reason, Set<UUID> members) {}

    static Proof groupProof(Group g, long tick) {
        var votes = new java.util.TreeMap<Integer, Set<UUID>>();
        var stalled = new HashSet<UUID>();
        int live = 0;
        for (Actor a : g.members) if (a.outcome == Outcome.IN_FLIGHT) {
            live++;
            var r = a.recovery;
            if (!a.readyForMove || a.postTick != tick - 1 || !r.active() || r.waiting || r.revision != g.revision || !r.exhausted) continue;
            boolean blocked = a.order == null && r.reportsBlock;
            if (blocked && r.sector >= g.frontier) votes.computeIfAbsent(r.sector, k -> new HashSet<>()).add(a.id);
            if (r.stationary(a.postTick) || blocked) stalled.add(a.id);
        }
        for (var entry : votes.entrySet()) if (entry.getValue().size() >= 2)
            return new Proof(g.revision, entry.getKey(), "SHARED_SECTION_BLOCKED", Set.copyOf(entry.getValue()));
        return live >= 2 && stalled.size() == live
                ? new Proof(g.revision, g.frontier, "GROUP_NO_PROGRESS", Set.copyOf(stalled)) : null;
    }

    static void updateGroupRequest(WaveMetrics metrics, Group g, long tick, boolean windowReady) {
        g.proofFresh = false;
        if (!windowReady) return; // keep pending open, no new vote or search while the window waits
        Proof proof = groupProof(g, tick);
        if (proof == null) {
            if (g.proof != null && g.members.stream().filter(a -> a.outcome == Outcome.IN_FLIGHT).allMatch(a -> a.readyForMove)) {
                cancelRebuild(metrics, g, tick, "PROOF_CLEARED", 0);
                g.proof = null;
            }
            return;
        }
        if (g.limitReported || !proof.equals(g.proof) && g.testedProofs.contains(proof)) return;
        g.proofFresh = true;
        if (proof.equals(g.proof)) return;
        var evidence = g.members.stream().filter(a -> proof.members().contains(a.id))
                .flatMap(a -> java.util.stream.Stream.of(a.recovery.cause, a.recovery.blockCause)).filter(id -> id > 0).distinct().toList();
        long trigger = metrics.event(tick, g.scope(), Kind.GROUP_TRIGGER, evidence, Map.of("reason", proof.reason(),
                "revision", proof.revision(), "section_cursor", proof.sector(), "reporting_uuids", g.members.stream()
                        .filter(a -> proof.members().contains(a.id)).map(a -> a.id).toList()));
        g.proof = proof;
        g.rebuild = proof.reason();
        recordRebuild(metrics, g, null, tick, trigger);
    }

    static boolean initialRoute(WaveMetrics metrics, Group g, long tick, LongFunction<RouteWork> route) {
        final String reason = "INITIAL_ROUTE";
        long trigger = GroupDecisionTrace.trigger(metrics, g, null, tick, reason, 0);
        var pending = GroupDecisionTrace.request(metrics, g, null, tick, reason, trigger);
        var before = metrics.recordingEvents() ? GroupDecisionTrace.snapshot(metrics, g, tick) : null;
        RouteWork work;
        try { work = route.apply(pending == null ? 0 : pending.id); }
        catch (RuntimeException error) {
            GroupDecisionTrace.decision(metrics, g, pending, tick, Status.CANCELED, "INITIAL_ROUTE_EXCEPTION",
                    before, null, 0, 0, "NO_ROUTE_INSTALLED", Map.of());
            throw error;
        }
        GroupDecisionTrace.decision(metrics, g, pending, tick, Status.EXECUTED, work.result(), before, work, 0,
                work.found() ? g.routeEvent : 0, work.found() ? "INITIAL_TRAIL_INSTALLED" : "NO_ROUTE_INSTALLED", Map.of());
        return work.found();
    }

    static boolean stepRebuild(WaveMetrics metrics, Group g, long tick, boolean ready, String window, boolean fresh,
                               LongFunction<RouteWork> route, RevisionDrop drop) {
        if (g.rebuild == null) return false;
        String gate = !ready ? "WAIT_WINDOW" : !fresh || !g.proofFresh ? "WAIT_GROUP_EVIDENCE" : tick < g.nextRebuild ? "COOLDOWN" : null;
        if (gate == null && g.rebuilds < WaveRules.MAX_REBUILDS && g.proof != null && g.testedProofs.contains(g.proof)) gate = "WAIT_CHANGED_EVIDENCE";
        if (gate != null) {
            GroupDecisionTrace.delay(metrics, g, tick, gate, window);
            return false;
        }
        var pending = g.request;
        var before = metrics.recordingEvents() ? GroupDecisionTrace.snapshot(metrics, g, tick) : null;
        if (g.rebuilds >= WaveRules.MAX_REBUILDS) {
            GroupDecisionTrace.decision(metrics, g, pending, tick, Status.LIMIT, "REBUILD_LIMIT",
                    before, null, 0, 0, "KEEP_TRAIL_AND_IN_FLIGHT", Map.of());
            g.request = null;
            g.rebuild = null;
            g.limitReported = true;
            return false;
        }
        g.rebuilds++;
        if (g.proof != null) g.testedProofs.add(g.proof);
        g.nextRebuild = tick + WaveRules.REBUILD_COOLDOWN;
        if (pending != null) pending.delay = null;
        var work = route.apply(pending == null ? 0 : pending.id);
        if (work.found()) {
            g.rebuild = null;
            g.request = null;
            long decision = GroupDecisionTrace.decision(metrics, g, pending, tick, Status.EXECUTED, work.result(),
                    before, work, 0, g.routeEvent, "PRESERVE_PREFIX_REBASE_SUFFIX", Map.of());
            g.cooldownCause = decision;
            long start = metrics.recordingEvents() ? System.nanoTime() : 0;
            for (var a : g.members) {
                a.traceRefusals = 0;
                if (a.outcome != Outcome.IN_FLIGHT) continue;
                if (a.order != null && a.order.targetCursor < g.trail.size()
                        && FlatTerrain.cell(a.order.path.getTarget()).equals(g.trail.get(a.order.targetCursor))
                        && (g.journey == null || g.journey.point(a.order.targetCursor).equals(a.order.path.getTarget()))) {
                    a.order.revision = g.revision; a.order.routeId = g.routeEvent; a.order.routePoints = g.trail.size();
                } else if (a.cursor > g.frontier || a.order != null) {
                    a.nextRequestCause = drop.drop(a, decision);
                    if (a.nextRequestCause == 0) a.nextRequestCause = decision;
                    a.nextRequestReason = "ROUTE_REVISION";
                    a.nextSearch = tick;
                }
                closeRecovery(metrics, a, tick, "ROUTE_REBASED", decision);
                a.failures = 0;
                if (metrics.enabled() && a.progressBasis != null) a.progressObserved(tick, "REBASE_RETAINED_PROGRESS");
            }
            g.proof = null;
            GroupDecisionTrace.effect(metrics, g, tick, decision, "REVISION_APPLIED", start == 0 ? -1 : System.nanoTime() - start);
        } else {
            long attempt = GroupDecisionTrace.decision(metrics, g, pending, tick, null, work.result(),
                    before, work, 0, 0, "KEEP_PENDING_AND_TRAIL", Map.of());
            g.cooldownCause = attempt;
            GroupDecisionTrace.effect(metrics, g, tick, attempt, "UNCHANGED_BY_SEARCH", -1);
        }
        return false;
    }

    static void triggerRebuild(WaveMetrics metrics, Group g, Actor a, long tick, String reason, long cause) {
        g.rebuild = reason;
        long trigger = GroupDecisionTrace.trigger(metrics, g, a, tick, reason, cause);
        recordRebuild(metrics, g, a, tick, trigger);
    }

    // On refusal branches call immediately after recording the existing T2 refusal. The gameplay
    // field may have been written just before other (unchanged) bookkeeping for the same branch.
    static void recordRebuild(WaveMetrics metrics, Group g, Actor a, long tick, long trigger) {
        if (!metrics.enabled()) return;
        var old = g.request;
        g.request = GroupDecisionTrace.request(metrics, g, a, tick, g.rebuild, trigger);
        if (old != null) GroupDecisionTrace.decision(metrics, g, old, tick, Status.REPLACED, "PENDING_OVERWRITTEN",
                null, null, g.request.id, 0, "NEW_REQUEST_TAKES_SLOT", Map.of());
    }

    static void cancelRebuild(WaveMetrics metrics, Group g, long tick, String why, long cause) {
        if (g.request != null) GroupDecisionTrace.decision(metrics, g, g.request, tick, Status.CANCELED, why, null, null, 0, cause,
                "NO_FURTHER_GROUP_EXECUTION", Map.of());
        g.request = null;
        g.rebuild = null;
    }

    private static boolean powered(Actor a) {
        return a.mob.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) > 1e-6;
    }

    private void advance(Actor a, MarchWindow.View view, long tick) {
        if (a.correction.corrected==tick-1) return; // never convert a correction into leg evidence
        if (a.surfaceJoin != null) return; // consumed and revalidated exclusively in continueSurfaceJoin
        if (a.swarm.issued!=null && a.swarm.post==tick-1) {
            var g=a.group;
            if (a.order==null && a.mob.position().equals(a.lastPosition) && a.cursor<=nextPublished(g)
                    && a.swarm.passed(a,tick,p -> flowCheck(a,view,p))) {
                var section=a.swarm.aim.section();
                int exit=section.terminal ? section.end-1 : section.end;
                g.frontier=Math.max(g.frontier,exit);
                a.cursor=Math.min(exit+1,g.trail.size()-1);
                a.earnedProgress=Math.max(a.earnedProgress,g.lengthAt[exit]);
                a.flow.gates++;
                a.failures=0;
                a.nextSearch=tick;
                if (metrics.enabled()) metrics.event(tick,a.scope(),Kind.MEMBER_TRIGGER,List.of(),Map.of(
                        "reason","SWARM_EXIT","route_cursor",a.cursor,"revision",g.revision,"post_tick",a.postTick,
                        "exit",LocalSweep.xyz(a.swarm.aim.exit()),"position",LocalSweep.xyz(a.lastPosition)));
            }
            a.swarm.issued=null;
            return;
        }
        if (a.order == null && (a.flow.sampled == tick - 1 || a.group.journey != null && a.flow.commanded != null
                && !a.recovery.active() && a.pendingPath == null)) {
            advanceFlow(a, view, tick);
            return;
        }
        if (a.bypass.pending != null || a.order != null && a.order.approach) return; // even the tick between the two paths earns no waypoint
        var g = a.group;
        int target = a.order == null ? a.cursor : a.order.targetCursor;
        if (target >= g.trail.size() || target == a.cursor && target == g.trail.size() - 1) return;
        boolean rejoin = target > a.cursor;
        BlockPos at = waypoint(g, target);
        if (g.journey != null && Math.abs(a.mob.getY() - at.getY()) > LocalSweep.CONTACT_EPS) return;
        if (a.lastPosition == null || !a.lastPosition.equals(a.mob.position())) return;
        if (!confirmPathLeg(a, at, tick, a.mob.getBbWidth(), a.mob.onGround(), a.mob.getNavigation().getPath(),
                feet -> terrain.arrival(a.mob, feet, view.allowed(), null) == FlatTerrain.Check.OK)) return;
        long evidence = closeRecovery(metrics, a, tick, rejoin ? "REJOINED_FORWARD" : "LEG_REACHED", 0);
        a.lastUsefulMotion = tick;
        a.failures = 0;
        a.nextSearch = tick;
        if (rejoin && target == a.cursor) { a.order.cursor = a.cursor; return; } // final path stays active until ARRIVAL
        long revisionCause = "ROUTE_REVISION".equals(a.nextRequestReason) ? a.nextRequestCause : 0;
        long legDrop = drop(a, tick, "LEG_REACHED", evidence);
        a.nextRequestCause = legDrop == 0 ? revisionCause : legDrop;
        a.nextRequestReason = "LEG_REACHED";
        event(tick, a.group.number, a.id, "LEG_REACHED", Integer.toString(a.cursor));
    }

    static boolean confirmPathLeg(Actor a, BlockPos at, long tick, float width, boolean grounded,
                                  net.minecraft.world.level.pathfinder.Path active, java.util.function.Predicate<Vec3> clear) {
        var o = a.order;
        int target = o == null ? a.cursor : o.targetCursor;
        var r = a.recovery;
        if (target > 0 && (r.sampled != tick - 1 || r.usefulTick < tick - 4)) return false;
        // For a three-cell native footprint the node denotes its corner, not its centre.
        // Only a consumed final step may earn this exit. Flow and final arrival have their own witnesses.
        if (width >= 2f && (o != null || target > 0)) {
            if (o == null || !grounded || a.postTick != tick - 1 || r.assignment != o
                    || r.sampled != a.postTick || r.usefulTick < r.nodeSince) return false;
            int last = o.nodes.size() - 1;
            if (r.node != last
                    || Math.abs(a.lastPosition.y - at.getY()) > LocalSweep.CONTACT_EPS
                    || LocalPathTrace.changed(o.path, active, a.cursor, o.cursor, a.group.revision, o.revision,
                        at, o::sameNodes, o.lastIndex) != null || active.getNextNodeIndex() != last
                    || !at.equals(o.nodes.get(last))) return false;
            var feet = WaveBypassJoin.feet(at, width);
            if (a.lastPosition.distanceToSqr(feet) > LEG_RADIUS * LEG_RADIUS || !clear.test(feet)) return false;
        } else if (a.lastPosition.distanceToSqr(Vec3.atBottomCenterOf(at)) > LEG_RADIUS * LEG_RADIUS) return false;
        return confirmLeg(a, target);
    }

    /** Called only after measured reach, never at search/installation time. */
    static boolean confirmLeg(Actor a, int target) {
        var g = a.group;
        if (target < a.cursor || target > nextPublished(g)) return false;
        g.frontier = Math.max(g.frontier, target);
        a.earnedProgress = Math.max(a.earnedProgress, g.lengthAt[target]);
        a.cursor = Math.min(g.trail.size() - 1, target + 1);
        return true;
    }

    private static long recoveryEvent(WaveMetrics metrics, Actor a, long tick, String reason, String basis, long extra) {
        return metrics.event(tick, a.scope(), Kind.MEMBER_TRIGGER, causes(a.recovery.cause, extra), Map.of(
                "reason", reason, "basis", basis, "slot", a.slot, "revision", a.group.revision,
                "route_cursor", a.cursor, "progress_blocks", a.earnedProgress,
                "sector", a.recovery.sector, "attempts", a.recovery.tried.size()));
    }

    static void startRecovery(WaveMetrics metrics, Actor a, long tick, String why, long evidence, boolean block) {
        var r = a.recovery;
        r.reportsBlock |= block;
        if (block) r.blockCause = evidence;
        if (r.active()) return;
        r.begin(tick, a.group.revision, Math.max(0, a.cursor - 1));
        r.cause = recoveryEvent(metrics, a, tick, "RECOVERY_STARTED", why, evidence);
    }

    static boolean assessStall(WaveMetrics metrics, Actor a, long tick, long check) {
        var r = a.recovery;
        if (!r.stationary(a.postTick)) return false;
        if (!r.active()) {
            a.stuck++;
            if (metrics.enabled()) metrics.row(File.EVENTS, tick, a.group.number, a.id, "STUCK", "NO_USEFUL_MOTION");
        }
        startRecovery(metrics, a, tick, "STUCK_WITH_VALID_PATH", check, false);
        if (tick - r.started >= WaveRecovery.LOCAL_TICKS || r.tried.size() >= WaveRecovery.LOCAL_TRIES)
            exhaustRecovery(metrics, a, tick, "VALID_PATH_NO_PROGRESS");
        return true;
    }

    static void exhaustRecovery(WaveMetrics metrics, Actor a, long tick, String why) {
        var r = a.recovery;
        if (!r.active() || r.exhausted) return;
        r.exhausted = true;
        r.cause = recoveryEvent(metrics, a, tick, "RECOVERY_EXHAUSTED", why, 0);
    }

    static long closeRecovery(WaveMetrics metrics, Actor a, long tick, String why, long evidence) {
        if (!a.recovery.active()) return 0;
        long end = recoveryEvent(metrics, a, tick, "RECOVERY_ENDED", why, evidence);
        a.surfaceJoin = null;
        a.surfaceLandingSince = WaveRecovery.NEVER;
        a.recovery.clear();
        return end;
    }

    record RecoveryPick(int target, boolean waitsForData) {}

    // A follower can run out of published targets before the head reaches the next waypoint.
    // Only that kind of exhaustion is reversible; retain all spent attempts and the same episode.
    static RecoveryPick recoveryGoal(WaveMetrics metrics, Actor a, long tick, BlockPos source,
                                     java.util.function.IntPredicate ready) {
        return recoveryGoal(metrics, a, tick, source, ready, null);
    }

    private static RecoveryPick recoveryGoal(WaveMetrics metrics, Actor a, long tick, BlockPos source,
                                              java.util.function.IntPredicate ready, SurfaceJoin forward) {
        var r = a.recovery;
        if (r.tried.size() >= WaveRecovery.LOCAL_TRIES) {
            exhaustRecovery(metrics, a, tick, "LOCAL_ATTEMPT_LIMIT");
            return new RecoveryPick(-1, false);
        }
        int published = Math.min(a.cursor + WaveRecovery.LOCAL_TRIES, nextPublished(a.group));
        if (r.exhausted) {
            if (r.exhaustedThrough < 0 || r.revision != a.group.revision || published <= r.exhaustedThrough)
                return new RecoveryPick(-1, false);
            r.exhausted = false;
            r.exhaustedThrough = -1;
            r.cause = recoveryEvent(metrics, a, tick, "RECOVERY_REOPENED", "TRAIL_EXTENDED", 0);
        }
        var pick = pickRecovery(a, source, ready, forward);
        r.waiting = pick.waitsForData();
        if (pick.target() < 0 && !r.waiting) {
            r.exhaustedThrough = published;
            exhaustRecovery(metrics, a, tick, "NO_UNTRIED_READY_JOIN");
        }
        return pick;
    }

    private SurfaceJoin straightRecovery(Actor a, MarchWindow.View view) {
        var g = a.group;
        return g.journey == null ? null : SurfaceJoin.forwardStraight(a.mob.position(), a.cursor,
                nextPublished(g), g.journey::point, p -> flowCheck(a, view, p));
    }

    static RecoveryPick pickRecovery(Actor a, BlockPos source, java.util.function.IntPredicate ready) {
        return pickRecovery(a, source, ready, null);
    }

    static RecoveryPick pickRecovery(Actor a, BlockPos source, java.util.function.IntPredicate ready, SurfaceJoin forward) {
        var r = a.recovery;
        boolean waiting = false;
        int end = Math.min(a.cursor + WaveRecovery.LOCAL_TRIES, nextPublished(a.group));
        for (int i = a.cursor + 1; i <= end; i++) {
            if (forward != null && forward.passed(i)) continue;
            if (r.tried.contains(new WaveRecovery.Attempt(i, source))) continue;
            if (ready.test(i)) return new RecoveryPick(i, false);
            waiting = true;
        }
        if ((forward == null || !forward.passed(a.cursor)) && !r.tried.contains(new WaveRecovery.Attempt(a.cursor, source))) {
            if (ready.test(a.cursor)) return new RecoveryPick(a.cursor, false);
            waiting = true;
        }
        return new RecoveryPick(-1, waiting);
    }

    private static double progress(Actor a) { return progress(a, a.mob.position()); }

    private static double progress(Actor a, Vec3 position) {
        if (a.cursor == 0) return 0;
        var g = a.group;
        if (a.cursor >= g.trail.size()) return g.length;
        return g.lengthAt[a.cursor - 1] + WaveRules.projection(g.trail.get(a.cursor - 1), g.trail.get(a.cursor), position.x, position.z);
    }

    private WaveGroupBreach.Section blockedSection(Group g, int cursor, BlockPos p) {
        if (cursor < 1 || cursor > nextPublished(g) || p.getY() < terrain.y || p.getY() > terrain.y + 1) return null;
        var before = g.trail.get(cursor - 1);
        var after = g.trail.get(cursor);
        int dx = after.x() - before.x(), dz = after.z() - before.z();
        if ((dx == 0) == (dz == 0)) return null;
        boolean x = dx != 0;
        int sign = Integer.signum(x ? dx : dz), plane = x ? p.getX() : p.getZ();
        int from = x ? before.x() : before.z(), to = x ? after.x() : after.z();
        return (plane - from) * sign >= 0 && (to - plane) * sign >= 1
                ? new WaveGroupBreach.Section(g.revision, cursor, x, sign, plane, terrain.y) : null;
    }

    private WaveBreachLane.Frame collectiveFrame(Actor a, WaveGroupBreach.Section section) {
        var g = a.group;
        if (section.revision() != g.revision || section.cursor() < a.cursor || section.cursor() > nextPublished(g)) return null;
        return new WaveBreachLane.Frame(a.mob.position(), a.mob.getBbWidth() / 2.0, a.mob.getBbHeight(),
                terrain.at(g.trail.get(section.cursor())), section.xAxis(), section.sign());
    }

    private WaveBreachWorld collectiveWorld(Actor a, MarchWindow.View view, WaveGroupBreach.Section section) {
        var f = collectiveFrame(a, section);
        if (f == null || !view.ready() || !goalReady(a, view, FlatTerrain.cell(f.goal()))) return null;
        int cursor = a.cursor;
        return new WaveBreachWorld(level, window, view, terrain, a.mob, () -> breachOwned(a)
                && a.group.revision == section.revision() && a.cursor == cursor, f, breachMaterials, true);
    }

    private void noteCollectiveObstruction(Actor a, MarchWindow.View view, long tick, int cursor, BlockPos block) {
        if (a.group.collective.decided) return;
        a.collectiveObstruction = null; a.collectiveReport = null;
        if (!a.readyForMove || !fresh(a, tick) || a.recovery.authorized != tick - 1) return;
        var section = blockedSection(a.group, cursor, block);
        if (section == null) return;
        var w = collectiveWorld(a, view, section);
        if (w == null || w.cell(block) != WaveBreachLane.Cell.FULL) return;
        var state = w.state(block);
        if (state != null) a.collectiveObstruction = new WaveGroupBreach.Obstruction(section, block, state, tick, a.nextRequestCause);
    }

    private void noteCollectiveRefusal(Actor a, MarchWindow.View view, long tick, BlockPos goal) {
        var proof = a.collectiveObstruction;
        if (!collectiveBreach || proof == null || a.group.collective.decided || a.order != null || !a.readyForMove
                || !fresh(a, tick) || proof.tick() >= tick || tick - proof.tick() > WaveGroupBreach.EVIDENCE_TICKS
                || !proof.section().beyond(goal)) return;
        var w = collectiveWorld(a, view, proof.section());
        if (w != null && w.state(proof.block()) == proof.state())
            a.collectiveReport = new WaveGroupBreach.Report(a.id, proof, goal, tick, a.nextRequestCause);
    }

    private boolean openCollectiveRequest(Group g, MarchWindow.View view, long tick) {
        var job = g.collective;
        if (job.decided || collectiveWorker != null || breachWorker != null || !view.ready() || g.count(Outcome.ARRIVED) != 0
                || g.members.stream().anyMatch(a -> a.breach.working || a.breach.retry || a.breach.retryIssued
                        || a.outcome == Outcome.IN_FLIGHT && a.bypass.current(g.revision, a.cursor, tick))) return false;
        var current = new ArrayList<WaveGroupBreach.Report>();
        for (Actor a : g.members) if (a.collectiveReport != null && a.outcome == Outcome.IN_FLIGHT && a.readyForMove && powered(a)
                && a.order == null && a.pendingPath == null && a.collectiveReport.current(tick, g.revision, a.postTick)) current.add(a.collectiveReport);
        for (var entry : WaveGroupBreach.quorum(current).entrySet()) {
            var section = entry.getKey();
            if (g.members.stream().filter(a -> a.outcome == Outcome.IN_FLIGHT).anyMatch(a -> {
                var box = a.mob.getBoundingBox();
                return !fresh(a, tick) || !section.before(box.minX, box.maxX, box.minZ, box.maxZ);
            })) continue;
            for (var vote : entry.getValue()) {
                var a = actors.get(vote.member());
                var w = collectiveWorld(a, view, section);
                if (w == null || collectiveReviews >= WaveGroupBreach.MAX_REVIEWS_PER_TICK) continue;
                var lane = WaveBreachLane.candidate(w.frame());
                if (lane == null || !section.matches(lane)) continue;
                collectiveReviews++;
                var same = entry.getValue().stream().filter(r -> {
                    var o = r.obstruction();
                    return w.cell(o.block()) == WaveBreachLane.Cell.FULL && w.state(o.block()) == o.state();
                }).toList();
                if (same.size() < 2 || !same.contains(vote)) continue;
                var footing = WaveBreach.footing(w);
                if (footing == null || !section.matches(footing.lane())) continue;
                var tickBefore = metrics.recordingEvents() ? GroupDecisionTrace.snapshot(metrics, g, tick) : null;
                long trigger = metrics.event(tick, g.scope(), Kind.GROUP_TRIGGER, WaveGroupBreach.parents(same, 0), Map.of(
                        "reason", "COLLECTIVE_BREACH_CANDIDATE", "revision", section.revision(), "section_cursor", section.cursor(),
                        "reporting_uuids", same.stream().map(WaveGroupBreach.Report::member).toList()));
                var pending = GroupDecisionTrace.request(metrics, g, null, tick, "COLLECTIVE_BREACH", trigger);
                var d = job.work.decideGroup(tick, w, footing);
                if (d == null) {
                    GroupDecisionTrace.decision(metrics, g, pending, tick, Status.CANCELED, "GROUP_BREACH_EVIDENCE_CHANGED",
                            tickBefore, null, 0, 0, "KEEP_TRAIL", Map.of());
                    return false;
                }
                job.decided = true; job.worker = a.id; job.section = section; job.workGoal = w.frame().goal();
                job.reports = same; job.request = pending == null ? 0 : pending.id;
                long choice = GroupBreachTrace.decision(metrics, g.scope(), job, tick, d, w.frame(), a.mob.position(), a.postTick);
                GroupDecisionTrace.decision(metrics, g, pending, tick, Status.EXECUTED, d.reason(), tickBefore, null,
                        0, choice, d.allowed() ? "GROUP_BREACH_WORK_ADMITTED" : "KEEP_TRAIL_NO_WORK", Map.of());
                if (!d.allowed()) return false;
                collectiveWorker = g;
                for (var member : g.members) if (member.outcome == Outcome.IN_FLIGHT) hold(member, tick, "GROUP_BREACH_WORK");
                return true;
            }
        }
        return false;
    }

    private void sustainCollective(Group g, MarchWindow.View view, long tick) {
        var job = g.collective;
        var a = actors.get(job.worker);
        if (a == null || !breachOwned(a) || !fresh(a, tick) || g.revision != job.section.revision()) {
            stopCollective(g, a, tick, "ORDER_OR_MEMBER_CHANGED"); return;
        }
        if (!view.ready()) {
            var frame = collectiveFrame(a, job.section);
            String failure = WaveBreachWorld.permission(level, a.mob, () -> breachOwned(a), true);
            if (failure == null && (frame == null || !window.ready(MarchWindow.chunk(a.mob.blockPosition()))))
                failure = "MEMBER_NOT_READY_DURING_WINDOW_WAIT";
            if (failure == null) failure = job.work.pauseWindow(tick, view.state(), frame);
            if (failure != null) stopCollective(g, a, tick, failure);
            else for (var member : g.members) if (member.outcome == Outcome.IN_FLIGHT) hold(member, tick, "GROUP_BREACH_PAUSE_" + view.state());
            return;
        }
        var w = a.readyForMove ? collectiveWorld(a, view, job.section) : null;
        if (w == null || !job.workGoal.equals(w.frame().goal())) { stopCollective(g, a, tick, "LANE_UNSAFE_OR_UNREADY"); return; }
        for (var member : g.members) if (member.outcome == Outcome.IN_FLIGHT) hold(member, tick, "GROUP_BREACH_WORK");
        job.work.step(tick, w, (event, reason, p, stage) -> collectiveSignal(g, tick, event, reason, p, stage));
    }

    private void collectiveSignal(Group g, long tick, String event, String reason, BlockPos p, int stage) {
        var job = g.collective;
        if (event.equals("STOP")) {
            if (collectiveWorker == g) collectiveWorker = null;
            if (job.work.retry) job.open(tick, collectiveAffected(g, job.section));
        }
        long cause = GroupBreachTrace.emit(metrics, g.scope(), job, tick, event, reason, p, stage, null, 0, Map.of());
        if (event.equals("STOP") && job.work.retry) {
            job.openCause = cause;
            cancelRebuild(metrics, g, tick, "GROUP_BREACH_PASSAGE_OPEN", cause);
            g.proof = null;
        }
    }

    static List<UUID> collectiveAffected(Group g, WaveGroupBreach.Section section) {
        return g.members.stream().filter(a -> a.outcome == Outcome.IN_FLIGHT && a.order == null && a.pendingPath == null
                && (a.collectiveObstruction != null && a.collectiveObstruction.section().equals(section)
                    || a.recovery.active() && a.cursor <= section.cursor())).map(a -> a.id).toList();
    }

    private void stopCollective(Group g, Actor a, long tick, String why) {
        var job = g.collective;
        if (job.work.working && job.work.target != null && a != null) level.destroyBlockProgress(a.mob.getId(), job.work.target, -1);
        job.work.finish(why, (event,reason,p,stage) -> collectiveSignal(g,tick,event,reason,p,stage));
    }

    private boolean resumeCollective(Actor a, MarchWindow.View view, long tick, String gate) {
        var g = a.group;
        var job = g.collective;
        if (!job.canIssue(a.id, tick, g.revision) || gate != null || !a.readyForMove || a.order != null || a.pendingPath != null) return false;
        int target = job.section.cursor();
        if (target < a.cursor || !goalReady(a, view, g.trail.get(target))) target = a.cursor;
        if (!goalReady(a, view, g.trail.get(target)) || nowSearches >= WaveRules.SEARCHES_PER_TICK) return false;
        job.issue(a.id);
        a.nextRequestReason = "GROUP_BREACH_PASSAGE_OPEN"; a.nextRequestCause = job.openCause;
        requestLocal(a, (MarchNavigation)a.mob.getNavigation(), view, tick, target, true, null);
        return true;
    }

    private WaveBreachLane.Frame breachFrame(Actor a) {
        var g = a.group;
        if (a.cursor <= 0 || a.cursor >= g.trail.size() || g.frontier < a.cursor) return null;
        var before = g.trail.get(a.cursor - 1);
        var goal = g.trail.get(a.cursor);
        int dx = goal.x() - before.x(), dz = goal.z() - before.z();
        if ((dx == 0) == (dz == 0)) return null;
        return new WaveBreachLane.Frame(a.mob.position(), a.mob.getBbWidth() / 2.0, a.mob.getBbHeight(), terrain.at(goal),
                dx != 0, Integer.signum(dx != 0 ? dx : dz));
    }

    private boolean breachOwned(Actor a) {
        return active() && a.outcome == Outcome.IN_FLIGHT && level.getEntity(a.id) == a.mob && ledger.owns(a.mob) && powered(a);
    }

    private WaveBreachWorld breachWorld(Actor a, MarchWindow.View view) {
        var frame = breachFrame(a);
        if (frame == null || !goalReady(a, view, FlatTerrain.cell(frame.goal()))) return null;
        int revision = a.group.revision, cursor = a.cursor;
        return new WaveBreachWorld(level, window, view, terrain, a.mob, () -> breachOwned(a)
                && a.group.revision == revision && a.cursor == cursor, frame, breachMaterials);
    }

    private boolean individualTailAllowed(Actor a, long tick, WaveBreachLane.Lane lane) {
        if (!collectiveBreach) return true;
        var g = a.group;
        if (lane == null || g.members.size() < 2) return false;
        var plane = new WaveGroupBreach.Section(g.revision, a.cursor, lane.xAxis(), lane.sign(), lane.plane(), lane.y());
        boolean isolated = g.members.stream().allMatch(other -> {
            if (other == a || other.outcome == Outcome.ARRIVED) return true;
            if (other.outcome != Outcome.IN_FLIGHT || !fresh(other, tick)) return false;
            var box = other.mob.getBoundingBox();
            return plane.after(box.minX, box.maxX, box.minZ, box.maxZ);
        });
        return WaveGroupBreach.individualAllowed(true, collectiveWorker != null || g.collective.retrying(tick, g.revision), isolated);
    }

    private void breachFailure(Actor a, MarchWindow.View view, long tick, BlockPos failedGoal) {
        if (!breachSettings.enabled() || a.order != null || !a.readyForMove || !powered(a)) return;
        var w = breachWorld(a, view);
        if (w == null || !goalReady(a, view, FlatTerrain.cell(failedGoal))) { a.breach.pause(); return; }
        // If a leg ahead failed, it must target the far side of the very same wall to add evidence.
        var f = w.frame();
        var lane = WaveBreachLane.candidate(f);
        if (lane == null || !individualTailAllowed(a, tick, lane)) { a.breach.pause(); return; }
        var to = Vec3.atBottomCenterOf(failedGoal);
        double far = lane.sign() > 0 ? lane.plane() + 1 : lane.plane();
        if ((f.longitudinal(to) - far) * lane.sign() < f.half() - LocalSweep.CONTACT_EPS) return;
        a.breach.failed(tick, a.nextRequestCause, failedGoal, w);
    }

    private boolean witnessedBreachPost(Actor a, long tick) {
        return fresh(a, tick) && WaveBreach.samePausePose(a.lastPosition, a.mob.position()) && breachOwned(a)
                && a.mob.waveMarching() && a.mob.isAlive() && !a.mob.isRemoved() && a.mob.onGround()
                && !a.mob.isInLiquid() && !a.mob.isPassenger() && window.ready(MarchWindow.chunk(a.mob.blockPosition()));
    }

    private boolean breach(Actor a, MarchWindow.View view, long tick, String gate) {
        if (!breachSettings.enabled()) return false;
        var b = a.breach;
        if (collectiveBreach && (b.working || b.retry || b.tracking())) {
            var f = breachFrame(a);
            var lane = b.working || b.retry ? b.lane : f == null ? null : WaveBreachLane.candidate(f);
            if (!individualTailAllowed(a, tick, lane)) {
                cancelBreach(a, tick, "GROUP_NO_LONGER_PAST_WALL"); b.pause(); return false;
            }
        }
        boolean changed = b.revision != a.group.revision || b.cursor != a.cursor;
        if (changed && (b.working || b.retry)) cancelBreach(a, tick, "ORDER_OR_MEMBER_CHANGED");
        if (b.working && !view.ready()) {
            var frame = breachFrame(a);
            String failure = WaveBreachWorld.permission(level, a.mob, () -> breachOwned(a));
            if (failure == null && (frame == null || !fresh(a, tick) || !window.ready(MarchWindow.chunk(a.mob.blockPosition()))))
                failure = "MEMBER_NOT_READY_DURING_WINDOW_WAIT";
            if (failure == null) failure = b.pauseWindow(tick, view.state(), frame);
            if (failure == null) {
                // No work adapter, no MOVE permit, no retry and no new ticket in this branch.
                hold(a, tick, "INDIVIDUAL_BREACH_PAUSE_" + view.state());
                return true;
            }
            cancelBreach(a, tick, failure);
        }
        if (!view.ready() && !changed && !b.working && b.tracking() && a.order == null && a.pendingPath == null
                && witnessedBreachPost(a, tick)
                && b.pauseBeforeDecision(tick, view.state(), breachFrame(a), a.lastPosition, a.progress)) {
            hold(a, tick, "INDIVIDUAL_BREACH_EVIDENCE_PAUSE_" + view.state());
            return true;
        }
        if (!a.readyForMove || gate != null || !powered(a)) {
            if (b.working) cancelBreach(a, tick, "MEMBER_OR_WINDOW_NOT_READY");
            b.pause();
            return false;
        }
        if (b.awaitingRecheck()) {
            if (changed || a.order != null || a.pendingPath != null || !witnessedBreachPost(a, tick)) b.pause();
            else b.recheckBeforeDecision(tick, a.lastPosition, a.progress, breachWorld(a, view));
        }
        b.observe(a.group.revision, a.cursor, tick, a.progress, a.lastPosition);
        if (b.working) {
            var w = breachWorld(a, view);
            if (w == null) cancelBreach(a, tick, "LANE_UNSAFE_OR_UNREADY");
            else {
                hold(a, tick, "INDIVIDUAL_BREACH");
                b.step(tick, w, breachSignal(a, tick));
                if (!b.working && breachWorker == a) breachWorker = null;
                return true;
            }
        }
        if (a.order != null || a.pendingPath != null) return false;
        if (b.retry) {
            if (nowSearches >= WaveRules.SEARCHES_PER_TICK || !goalReady(a, view, a.group.trail.get(a.cursor))) {
                hold(a, tick, "WAIT_BREACH_RESUME");
                return true;
            }
            b.retry = false; b.retryIssued = true;
            a.nextRequestReason = "BREACH_PASSAGE_OPEN"; a.nextRequestCause = b.cause;
            requestLocal(a, (MarchNavigation) a.mob.getNavigation(), view, tick, a.cursor, true, null);
            return true;
        }
        if (breachWorker != null || breachReviews >= 2 || !b.eligible(breachSettings, tick)) return false;
        breachReviews++;
        var w = breachWorld(a, view);
        if (w == null) { b.pause(); return false; }
        var decision = b.decide(breachSettings, tick, a.progress, w, () -> a.mob.getRandom().nextInt(100));
        if (decision == null) return false;
        breachTrace(a).decision(b, tick, decision, breachSettings.chancePercent(), w.frame());
        if (!decision.allowed()) return false;
        breachWorker = a;
        // Always start work after the decision tick, through the same holds as the march.
        hold(a, tick, "INDIVIDUAL_BREACH");
        return true;
    }

    private WaveBreachTrace breachTrace(Actor a) { return new WaveBreachTrace(metrics, a.scope(), a.slot, a.mob.position(), a.postTick); }

    private WaveBreach.Signal breachSignal(Actor a, long tick) {
        return (event, reason, p, stage) -> breachTrace(a).emit(a.breach, tick, event, reason, p, stage, 0, Map.of());
    }

    private void cancelBreach(Actor a, long tick, String why) {
        var b = a.breach;
        if (b.working && b.target != null) level.destroyBlockProgress(a.mob.getId(), b.target, -1);
        b.finish(why, breachSignal(a, tick));
        b.retry = b.retryIssued = false;
        if (breachWorker == a) breachWorker = null;
    }

    private boolean bypassEnabled(Actor a) {
        return collectiveBreach && NavigationConfig.waveGroupBreachEnabled() && a.group.collective.work.began == 0
                && !a.breach.working && !a.breach.retry && !a.breach.retryIssued;
    }

    private void considerBypass(Actor a, MarchWindow.View view, long tick, int target, net.minecraft.world.level.pathfinder.Path partial) {
        var g = a.group;
        if (!bypassEnabled(a) || a.bypass.spent || a.bypass.pending != null || a.order != null || !a.readyForMove
                || target != a.cursor || target < 1 || target >= g.trail.size() - 1 || target > nextPublished(g)) return;
        var goal = terrain.at(g.trail.get(target));
        var point = WaveBypassJoin.hint(partial, terrain.at(g.trail.get(target - 1)), goal, a.mob.position(), a.mob.getBbWidth(), LOCAL_RANGE);
        if (point == null || !goalReady(a, view, FlatTerrain.cell(point))
                || remaining(a, partial, view, Check.NEW_PATH, false, null).check() != FlatTerrain.Check.OK
                || terrain.stitch(a.mob, WaveBypassJoin.feet(point, a.mob.getBbWidth()), goal, view.allowed()) != FlatTerrain.Check.OK) return;
        // Both actual legs were checked; the partial object is never installed or retained.
        long hint = metrics.event(tick, a.scope(), Kind.MEMBER_TRIGGER, causes(a.nextRequestCause), Map.of(
                "reason", "N5_BYPASS_HINT", "anchor", LocalSweep.xyz(point), "goal", LocalSweep.xyz(goal),
                "route_cursor", target, "revision", g.revision));
        a.bypass.arm(point, g.revision, target, hint == 0 ? a.nextRequestCause : hint, tick);
    }

    private boolean tryBypass(Actor a, MarchNavigation nav, MarchWindow.View view, long tick) {
        var work = a.bypass;
        if (work.pending == null || !powered(a)) return false;
        var phase = work.nextSearch();
        if (phase == WaveBypassJoin.Step.NONE) return false;
        var goal = terrain.at(a.group.trail.get(a.cursor));
        var anchor = work.pending.anchor();
        Vec3 from = phase == WaveBypassJoin.Step.APPROACH ? WaveBypassJoin.feet(anchor, a.mob.getBbWidth()) : a.mob.position();
        var stitch = terrain.stitch(a.mob, from, goal, view.allowed());
        if (stitch == FlatTerrain.Check.UNKNOWN || stitch == FlatTerrain.Check.WINDOW || stitch == FlatTerrain.Check.NOT_TICKING
                || !goalReady(a, view, FlatTerrain.cell(phase == WaveBypassJoin.Step.APPROACH ? anchor : goal))) {
            hold(a, tick, "WAIT_BYPASS_STITCH"); return true;
        }
        if (stitch != FlatTerrain.Check.OK) { stopBypass(a, tick, "STITCH_" + stitch); return false; }
        if (phase == WaveBypassJoin.Step.APPROACH) a.nextRequestCause = work.pending.cause();
        work.issue(phase);
        requestLocal(a, nav, view, tick, a.cursor, false, null, phase);
        return true;
    }

    private boolean finishBypassAnchor(Actor a, MarchWindow.View view, long tick, net.minecraft.world.level.pathfinder.Path path, Order order, long check) {
        if (!fresh(a, tick) || !a.lastPosition.equals(a.mob.position()) || !WaveBypassJoin.reached(path, a.lastPosition, a.mob.getBbWidth())) return false;
        var goal = terrain.at(a.group.trail.get(a.cursor));
        var stitch = terrain.stitch(a.mob, a.lastPosition, goal, view.allowed());
        if (stitch == FlatTerrain.Check.UNKNOWN || stitch == FlatTerrain.Check.WINDOW || stitch == FlatTerrain.Check.NOT_TICKING) {
            hold(a, tick, "WAIT_BYPASS_STITCH"); return true;
        }
        if (stitch != FlatTerrain.Check.OK) { stopBypass(a, tick, "STITCH_" + stitch); hold(a, tick, "BYPASS_STOPPED"); return true; }
        long prior = drop(a, tick, "N5_BYPASS_ANCHOR_REACHED", check);
        a.bypass.anchorReached();
        a.nextRequestCause = metrics.event(tick, a.scope(), Kind.MEMBER_TRIGGER, causes(prior, order.assignment), Map.of(
                "reason", "N5_BYPASS_ANCHOR_REACHED", "anchor", LocalSweep.xyz(path.getTarget()), "goal", LocalSweep.xyz(goal),
                "route_cursor", a.cursor, "revision", a.group.revision));
        hold(a, tick, "N5_BYPASS_REJOIN");
        return true;
    }

    private void stopBypass(Actor a, long tick, String reason) {
        if (a.order != null && a.order.approach) drop(a, tick, "N5_BYPASS_STOPPED_" + reason, 0);
        if (a.pendingPath != null && a.pendingPath.bypass() != WaveBypassJoin.Step.NONE)
            discardSearch(a, tick, "N5_BYPASS_STOPPED_" + reason, 0);
        a.bypass.finish();
    }

    private void refuseBypass(Actor a, long tick, long request, long path, long check, String why, String condition, long ns) {
        if (metrics.enabled()) localRefusal(a, tick, request, path, check, why,
                condition == null ? null : LocalPathTrace.failure(condition), ns, Map.of());
        a.bypass.finish();
        hold(a, tick, "BYPASS_STOPPED");
    }

    private WaveFlow.Result flowCheck(Actor a, MarchWindow.View view, Vec3... points) {
        long start = System.nanoTime();
        try {
            if (a.group.journey != null) return a.group.journey.flowCheck(a, view.allowed(), points);
            return WaveFlowTerrain.check(flowTerrain, a.mob.getBbWidth() / 2.0, a.mob.getBbHeight(), view.allowed(), points);
        }
        finally {
            a.group.flowSweeps++;
            a.group.flowSweepNs += System.nanoTime() - start;
        }
    }

    static boolean confirmFlowGate(Actor a, Vec3 pose, long tick, WaveFlow.Sweep sweep) {
        var f = a.flow.commanded;
        if (!a.flow.crossed || !a.flow.current(a.group.revision, tick - 1) || a.postTick != tick - 1
                || f == null || f.cursor() != a.cursor || a.cursor >= a.group.trail.size() - 1
                || !pose.equals(a.lastPosition) || a.cursor > nextPublished(a.group)) return false;
        // A projection on the far side of a wall is not a passed gate. Cross-section is live,
        // in the actual window, and is only tested after adjacent, consumed MOVE/POST evidence.
        return sweep.path(pose, f.crossSection(pose)).check() == FlatTerrain.Check.OK && confirmLeg(a, a.cursor);
    }

    private void advanceFlow(Actor a, MarchWindow.View view, long tick) {
        var pose = a.mob.position();
        var f = a.flow.commanded;
        WaveFlow.Sweep sweep = points -> flowCheck(a, view, points);
        boolean offHeight = a.group.journey != null && Math.abs(pose.y - waypoint(a.group, a.cursor).getY()) > LocalSweep.CONTACT_EPS;
        boolean ledge = a.group.journey != null && a.cursor < a.group.trail.size() - 1 && pose.equals(a.lastPosition)
                && !a.recovery.active() && f != null && f.cursor() == a.cursor
                && (offHeight ? a.landing.onExit(tick, a.group.revision, f, pose,
                        Vec3.atBottomCenterOf(waypoint(a.group, a.cursor + 1)), a.mob.getBbWidth()/2.0, sweep)
                        : a.landing.near(tick, a.group.revision, f, pose, sweep));
        if (offHeight && !ledge) return;
        if (ledge ? !confirmLeg(a, a.cursor) : !confirmFlowGate(a, pose, tick, sweep)) return;
        a.flow.gates++;
        a.failures = 0;
        a.nextSearch = tick;
        a.nextRequestReason = "FLOW_GATE_PASSED";
        event(tick, a.group.number, a.id, "FLOW_GATE_PASSED", Integer.toString(a.cursor - 1));
        if (metrics.enabled()) metrics.event(tick, a.scope(), Kind.MEMBER_TRIGGER, List.of(), Map.of(
                "reason", "FLOW_GATE_PASSED", "basis", offHeight ? "SURFACE_EXIT_STEP" : ledge ? "SURFACE_GROUNDED_REACH" : "ADJACENT_DRIVEN_POST_AND_LIVE_CROSS_SECTION",
                "post_tick", a.postTick, "position", LocalSweep.xyz(pose), "route_cursor", a.cursor,
                "gate_cursor", f.cursor(), "frontier_cursor", a.group.frontier, "revision", a.group.revision));
    }

    /** Ordinary local movement. A mandatory refusal, unlike a shoulder refusal, enters existing N2 arbitration. */
    private boolean tryFlow(Actor a, MarchNavigation nav, MarchWindow.View view, long tick, List<WaveFlow.Peer> peers) {
        var g = a.group;
        if (a.flow.powerHold) {
            if (!powered(a)) { hold(a, tick, "FLOW_NO_WALK_SPEED"); return true; }
            a.flow.powerHold = false;
        }
        if (a.recovery.active() || a.bypass.pending != null || a.breach.working || a.breach.retryIssued || nav.getPath() != null) return false;
        var frame = g.journey == null ? WaveFlow.frame(g.trail, a.cursor, terrain.y) : g.journey.frame(g, a.cursor, a.mob.position());
        if (frame == null) return false;
        if (a.flow.sampled == tick - 1 && a.flow.stalled >= WaveRules.STUCK_TICKS) {
            a.stuck++;
            startRecovery(metrics, a, tick, "FLOW_NO_USEFUL_MOTION", 0, false);
            if (!powered(a)) {
                a.flow.powerHold = true;
                hold(a, tick, "FLOW_NO_WALK_SPEED");
                return true;
            }
            return false;
        }
        var from = a.mob.position();
        long start = System.nanoTime();
        WaveFlow.Sweep sweep = points -> flowCheck(a, view, points);
        if (g.journey!=null && g.driver!=null && g.driver.navigator!=null && !g.driver.failed
                && a.cursor>0 && a.swarm.stalled<WaveRules.STUCK_TICKS) {
            var aim=g.driver.navigator.plan(a,tick,sweep);
            g.driver.ns+=System.nanoTime()-start;
            if (aim==SwarmNavigator.WAIT) { hold(a,tick,"WAIT_SWARM_FIELD"); return true; }
            if (aim!=null) {
                if (swarmRecovery.attempt(this,a,view,tick,aim)) {
                    hold(a,tick,"SWARM_CORRECTION");
                    return true;
                }
                a.flow.commanded=null;
                a.flow.permits++;
                a.swarm.aim=aim;
                a.swarm.issued=new MarchNavigation.FlowStep(from,aim.wanted(),a.mob.getBbWidth(),a.mob.getBbHeight(),
                        a.lagging ? march.catchUpSpeed() : march.speed(),tick);
                nav.authorize(a.swarm.issued);
                a.recovery.authorized=tick;
                resume(a);
                return true;
            }
        }
        var plan = a.flow.plan(frame, g.revision, a.slot, from, peers, a.mob.getBbWidth(), sweep, g.journey != null);
        if (g.driver != null && g.driver.custom()) {
            plan = g.driver.steer(a,tick,plan,() -> new SurfaceWorld(level,terrain.bounds,view.allowed(),true,null),sweep);
            if (g.driver.failed && metrics.enabled()) metrics.event(tick,g.scope(),Kind.GROUP_TRIGGER,List.of(),
                    Map.of("reason","MARCH_ALGORITHM_FAILED", "algorithm",g.driver.id.toString(),"fallback",MarchAlgorithms.CLASSIC.toString()));
        }
        var check = plan.required().check();
        if (g.journey != null && check == FlatTerrain.Check.HEIGHT && waitSurfaceLanding(a, view, tick, frame)) return true;
        if (check == FlatTerrain.Check.UNKNOWN || check == FlatTerrain.Check.WINDOW || check == FlatTerrain.Check.NOT_TICKING) {
            a.recovery.waiting = true;
            hold(a, tick, "WAIT_FLOW_" + check);
            return true;
        }
        if (check != FlatTerrain.Check.OK || plan.wanted() == null) {
            var obstruction = plan.required().obstruction();
            String reason = "FLOW_REQUIRED_" + (check == FlatTerrain.Check.OK ? "NO_FORWARD_AIM" : check.name());
            long evidence = metrics.enabled() ? metrics.event(tick, a.scope(), Kind.MEMBER_TRIGGER, List.of(), Map.of(
                    "reason", reason, "basis", "LIVE_N1_REQUIRED_SPINE", "route_cursor", a.cursor,
                    "position", LocalSweep.xyz(from), "block", observed(obstruction == null ? null : LocalSweep.xyz(obstruction)),
                    "elapsed_ns", System.nanoTime() - start)) : 0;
            a.nextRequestReason = reason;
            a.nextRequestCause = evidence;
            if (collectiveBreach && check == FlatTerrain.Check.BLOCKED && obstruction != null)
                noteCollectiveObstruction(a, view, tick, a.cursor, obstruction);
            startRecovery(metrics, a, tick, reason, evidence, check == FlatTerrain.Check.BLOCKED);
            return false;
        }
        a.flow.commanded = plan.frame();
        if (a.flow.permits++ == 0) event(tick, g.number, a.id, "FLOW_FIRST_PERMIT", "live N1 spine and drive aim");
        double speed = (a.lagging ? march.catchUpSpeed() : march.speed()) * plan.frame().speedFactor(from);
        a.flowPermit = new MarchNavigation.FlowStep(from, plan.wanted(), a.mob.getBbWidth(), a.mob.getBbHeight(), speed, tick);
        nav.authorize(a.flowPermit);
        a.recovery.authorized = tick;
        resume(a);
        return true;
    }

    private boolean waitSurfaceLanding(Actor a, MarchWindow.View view, long tick, WaveFlow.Frame frame) {
        var pos = a.mob.position();
        WaveFlow.Sweep sweep = p -> flowCheck(a, view, p);
        var support = sweep.path(pos, pos).check();
        if (!SurfaceHandoff.lowerLanding(pos, support, sweep)
                && (frame == null || !SurfaceHandoff.leavingLedge(frame, pos, support))) {
            a.surfaceLandingSince = WaveRecovery.NEVER;
            return false;
        }
        if (a.surfaceLandingSince == WaveRecovery.NEVER) a.surfaceLandingSince = tick;
        if (tick - a.surfaceLandingSince >= SurfaceHandoff.LANDING_TICKS)
            end(a, Outcome.ABORTED, tick, "SURFACE_LANDING_TIMEOUT");
        else {
            a.recovery.waiting = true;
            hold(a, tick, "WAIT_SURFACE_LANDING");
        }
        return true;
    }

    private boolean continueSurfaceJoin(Actor a, MarchNavigation nav, MarchWindow.View view, long tick) {
        var g = a.group;
        var recovery = a.recovery;
        if (g.journey == null || !recovery.active() || nav.getPath() != null) return false;
        int published = nextPublished(g);
        var pos = a.mob.position();
        boolean canStep = a.mob.maxUpStep() >= 1;
        WaveFlow.Sweep sweep = p -> flowCheck(a, view, p);
        if (a.surfaceJoin == null && tick >= a.nextSearch && recovery.surfaceBudgetStop(tick) == null
                && nowSearches < WaveRules.SEARCHES_PER_TICK) {
            var source = a.mob.blockPosition().immutable();
            var join = SurfaceJoin.choose(pos, a.cursor, published, g.journey::point, canStep,
                    (i, uphill) -> !recovery.tried.contains(new WaveRecovery.Attempt(i, source, uphill)), sweep);
            if (join != null) {
                nowSearches++;
                recovery.tried.add(new WaveRecovery.Attempt(join.target(), source, join.uphill()));
                a.flow.commanded = null;
                a.surfaceJoin = join;
                event(tick, g.number, a.id, "SURFACE_JOIN", (join.uphill() ? "UP_1:" : "") + join.target());
            }
        }
        var join = a.surfaceJoin;
        if (join == null) return false;
        var check = tick - recovery.started < WaveRecovery.LOCAL_TICKS && join.valid(a.cursor, published, g.journey::point)
                ? join.check(pos, canStep, sweep) : FlatTerrain.Check.PATH_CHANGED;
        if (check == FlatTerrain.Check.WINDOW || check == FlatTerrain.Check.NOT_TICKING || check == FlatTerrain.Check.UNKNOWN) {
            recovery.waiting = true;
            hold(a, tick, "WAIT_SURFACE_JOIN_" + check);
            return true;
        }
        if (check == FlatTerrain.Check.OK) {
            if (powered(a) && pos.equals(a.lastPosition) && join.reached(tick, pos) && confirmLeg(a, join.target())) {
                closeRecovery(metrics, a, tick, "REJOINED_FORWARD", 0);
                a.failures = 0;
                a.nextSearch = tick;
                a.lastUsefulMotion = tick;
                hold(a, tick, "SURFACE_JOIN_REACHED");
            } else {
                nav.authorize(new MarchNavigation.FlowStep(pos, join.goal(), a.mob.getBbWidth(), a.mob.getBbHeight(), march.speed(), tick));
                recovery.waiting = false;
                recovery.authorized = tick;
                resume(a);
            }
            return true;
        }
        a.surfaceJoin = null;
        return false;
    }

    private void maintain(Actor a, MarchWindow.View view, long tick, String gate, List<WaveFlow.Peer> peers) {
        var g = a.group;
        if (a.bypass.pending != null && (!bypassEnabled(a) || !a.bypass.current(g.revision, a.cursor, tick)))
            stopBypass(a, tick, "STALE_OR_TIMEOUT");
        if (a.cursor >= g.trail.size()) { cancelBreach(a, tick, "ORDER_OR_MEMBER_CHANGED"); hold(a, tick, "NO_LEG"); return; }
        if (breach(a, view, tick, gate) || resumeCollective(a, view, tick, gate)) return;
        var r = a.recovery;
        if (a.pendingPath != null && (a.pendingPath.cursor() != a.cursor || a.pendingPath.revision() != g.revision
                || a.pendingPath.groupOpening() && !g.collective.retrying(tick, g.revision)))
            discardSearch(a, tick, "DEFERRED_OBSOLETE", 0);
        if (!a.readyForMove) { r.waiting = true; hold(a, tick, gate); return; }
        r.waiting = false;
        var nav = (MarchNavigation) a.mob.getNavigation();
        if (a.pendingPath != null) {
            r.waiting = true;
            if (gate != null || tick < a.nextSearch) hold(a, tick, gate == null ? "WAIT_NEW_DATA" : gate);
            else checkFound(a, nav, view, tick);
            return;
        }
        if (a.order != null) {
            var o = a.order;
            var goal = o.approach ? a.bypass.pending.anchor() : waypoint(g, o.targetCursor);
            var audit = trace.begin(Stage.REMAINING, g.number, a.slot);
            long start = System.nanoTime();
            var active = nav.getPath();
            String change = LocalPathTrace.changed(o.path, active, a.cursor, o.cursor, g.revision, o.revision, goal, o::sameNodes, o.lastIndex);
            var plan = change != null ? LocalSweep.Plan.refuse(FlatTerrain.Check.PATH_CHANGED)
                    : remaining(a, active, view, Check.REMAINING_PATH, gate == null, audit);
            FlatTerrain.Check valid = plan.check();
            long ns = System.nanoTime() - start;
            g.validationNs += ns;
            g.validations++;
            boolean transition = valid == FlatTerrain.Check.OK && (view.epoch() != o.epoch || a.mob.wavePaused() != (gate != null));
            long checkId = 0;
            if (metrics.enabled() && (metrics.full() || valid != FlatTerrain.Check.OK || transition)) {
                var context = audit == null ? Map.<String, Object>of() : checkContext(a, o.routeId, o.targetCursor, o.routePoints);
                if (audit != null) {
                    if (change != null) audit.fail("PATH_CHANGED", change, null, null, null);
                    context.put("observed_live_next_index", active == null ? NOT_APPLICABLE : active.getNextNodeIndex());
                    context.put("same_path_object", active == o.path);
                    context.put("previous_expected_index", o.lastIndex);
                    context.put("window_epoch", view.epoch());
                    context.put("route_cursor", a.cursor);
                    context.put("target_route_cursor", o.targetCursor);
                }
                int index = active == o.path && change == null && audit != null ? active.getNextNodeIndex() : -1;
                checkId = trace.checked(tick, a.scope(), Stage.REMAINING, audit, valid, ns, 0, 0, o.assignment, context, index, o.nodes.size());
            }
            if (valid == FlatTerrain.Check.OK) {
                o.lastIndex = active.getNextNodeIndex();
                if (transition) {
                    nav(a, tick, gate == null ? "KEEP" : "HOLD_PATH", gate, goal, ns, o.nodes.size(), null);
                    if (gate == null) {
                        g.reuses++;
                        if (metrics.enabled()) metrics.event(tick, a.scope(), Kind.PATH_REUSE, causes(checkId),
                                Map.of("assignment_id", o.assignment, "node_index", o.lastIndex, "window_epoch", view.epoch()));
                    }
                    o.epoch = view.epoch();
                }
                if (gate == null) {
                    if (o.approach && finishBypassAnchor(a, view, tick, active, o, checkId)) return;
                    boolean stalled = !o.approach && assessStall(metrics, a, tick, checkId);
                    // Keep the checked input if the optional forward recovery probe fails, and
                    // do not spend a search at all while the member has no effective walk speed.
                    nav.authorize(nav.step(active, plan.targetIndex(), tick));
                    r.authorized = tick;
                    resume(a);
                    if (stalled && !r.exhausted && r.stationaryWithPower(a.postTick) && powered(a)
                            && tick >= a.nextSearch && nowSearches < WaveRules.SEARCHES_PER_TICK) {
                        var candidate = pickRecovery(a, a.mob.blockPosition(),
                                i -> i > o.targetCursor && goalReady(a, view, g.trail.get(i)), straightRecovery(a, view));
                        if (candidate.target() > o.targetCursor) requestLocal(a, nav, view, tick, candidate.target());
                    }
                } else hold(a, tick, gate);
                return;
            }
            if (valid == FlatTerrain.Check.WINDOW || valid == FlatTerrain.Check.NOT_TICKING || valid == FlatTerrain.Check.UNKNOWN) {
                // Losing the window is not a failed route. Retain the current assignment and cursor, no drive.
                r.waiting = true;
                a.breach.pause();
                hold(a, tick, "WAIT_ACTIVE_" + valid);
                return;
            }
            if (o.approach) { stopBypass(a, tick, "ACTIVE_" + valid); hold(a, tick, "BYPASS_STOPPED"); return; }
            if (g.journey != null && valid == FlatTerrain.Check.HEIGHT && waitSurfaceLanding(a, view, tick, null)) {
                if (a.outcome == Outcome.IN_FLIGHT) {
                    long dropId = drop(a, tick, "SURFACE_LANDING", checkId);
                    startRecovery(metrics, a, tick, "SURFACE_LANDING", dropId, false);
                }
                return; // the stale pose was not a failed search; probe again from the real landing
            }
            long dropId = drop(a, tick, valid.name(), checkId);
            a.nextSearch = tick + RETRY;
            refusal(a, tick, "ACTIVE_" + valid, goal, ns, null);
            if (metrics.enabled()) {
                a.nextRequestReason = "RETRY_ACTIVE_" + valid;
                var evidence = collectiveBreach && plan.obstruction() != null
                        ? Map.<String, Object>of("obstruction", LocalSweep.xyz(plan.obstruction()), "assignment_id", o.assignment,
                                "reason", "ACTIVE_" + valid, "elapsed_ns", ns)
                        : Map.<String, Object>of("assignment_id", o.assignment, "reason", "ACTIVE_" + valid, "elapsed_ns", ns);
                a.nextRequestCause = metrics.event(tick, a.scope(), Kind.PATH_REFUSAL, causes(checkId, dropId), evidence);
            }
            if (collectiveBreach && valid == FlatTerrain.Check.BLOCKED && plan.obstruction() != null)
                noteCollectiveObstruction(a, view, tick, o.targetCursor, plan.obstruction());
            startRecovery(metrics, a, tick, "ACTIVE_" + valid, a.nextRequestCause, valid == FlatTerrain.Check.BLOCKED);
        }
        if (gate != null) { hold(a, tick, gate); return; }
        if (tryFlow(a, nav, view, tick, peers)) return;
        if (g.journey != null && waitSurfaceLanding(a, view, tick, null)) return;
        if (continueSurfaceJoin(a, nav, view, tick)) return;
        String surfaceStop = g.journey == null ? null : r.surfaceBudgetStop(tick);
        if (surfaceStop != null) {
            exhaustRecovery(metrics, a, tick, surfaceStop);
            end(a, Outcome.ABORTED, tick, "SURFACE_RECOVERY_" + surfaceStop, r.cause);
            return;
        }
        if (tick < a.nextSearch || nowSearches >= WaveRules.SEARCHES_PER_TICK) { hold(a, tick, "SEARCH_WAIT"); return; }
        if (tryBypass(a, nav, view, tick)) return;
        BlockPos source = a.mob.blockPosition();
        int targetCursor = a.cursor;
        if (r.active()) {
            var pick = recoveryGoal(metrics, a, tick, source, i -> goalReady(a, view, g.trail.get(i)), straightRecovery(a, view));
            if (pick.target() < 0) {
                if (a.breach.tracking()) {
                    var w = breachWorld(a, view);
                    if (w == null) a.breach.pause();
                    else {
                        var probe = a.breach.probe(w, breachSettings, p -> goalReady(a, view, FlatTerrain.cell(p)));
                        if (probe != null) { requestLocal(a, nav, view, tick, a.cursor, false, probe); return; }
                    }
                }
                // Waiting for a distant N2 waypoint is not a refusal; when a nearby lane still has
                // real evidence it does not invalidate the observation of no movement at this body.
                if (r.waiting || g.journey != null) a.nextSearch = tick + RETRY;
                hold(a, tick, r.waiting ? "WAIT_RECOVERY_GOAL" : "RECOVERY_EXHAUSTED");
                return;
            }
            targetCursor = pick.target();
        } else if (!goalReady(a, view, g.trail.get(targetCursor))) {
            r.waiting = true;
            a.breach.pause();
            a.nextSearch = tick + RETRY;
            hold(a, tick, "WAIT_LOCAL_GOAL");
            return;
        }
        requestLocal(a, nav, view, tick, targetCursor);
    }

    private void requestLocal(Actor a, MarchNavigation nav, MarchWindow.View view, long tick, int targetCursor) {
        requestLocal(a, nav, view, tick, targetCursor, false, null);
    }

    private void requestLocal(Actor a, MarchNavigation nav, MarchWindow.View view, long tick, int targetCursor,
                              boolean afterOpening, BlockPos probe) {
        requestLocal(a, nav, view, tick, targetCursor, afterOpening, probe, WaveBypassJoin.Step.NONE);
    }

    private void requestLocal(Actor a, MarchNavigation nav, MarchWindow.View view, long tick, int targetCursor,
                              boolean afterOpening, BlockPos probe, WaveBypassJoin.Step bypass) {
        var g = a.group;
        var r = a.recovery;
        var goal = bypass == WaveBypassJoin.Step.APPROACH ? a.bypass.pending.anchor()
                : probe == null ? waypoint(g, targetCursor) : probe;
        // PathNavigationRegion may fetch the entire rectangle, not just the chosen path.
        // Never construct it across a missing edge of a partial surface window.
        if (g.journey != null && !nativeAreaReady(a.mob.blockPosition(), view.allowed(), window::ready)) {
            if (a.order == null) {
                r.waiting = true;
                hold(a, tick, "WAIT_NATIVE_AREA");
            }
            return;
        }
        nowSearches++;
        g.requests++;
        a.nextSearch = tick + RETRY;
        var attempt = new WaveRecovery.Attempt(targetCursor, a.mob.blockPosition().immutable());
        if (r.active() && !afterOpening && probe == null && bypass == WaveBypassJoin.Step.NONE) r.tried.add(attempt);
        boolean groupOpening = afterOpening && a.group.collective.issued.contains(a.id) && a.group.collective.pending.contains(a.id);
        String reason = bypass != WaveBypassJoin.Step.NONE ? "N5_BYPASS_" + bypass.name()
                : probe != null ? "BREACH_DIAGNOSTIC" : afterOpening ? a.nextRequestReason
                : targetCursor > a.cursor ? "RECOVERY_FORWARD" : a.nextRequestReason;
        nav(a, tick, "LOCAL_REQUEST", probe != null || afterOpening || bypass != WaveBypassJoin.Step.NONE || targetCursor > a.cursor
                ? reason : null, goal, null, null, null);
        long request = metrics.enabled() ? trace.request(tick, a.scope(), LocalPathTrace.route(g.routeEvent, targetCursor, g.trail.size()),
                a.slot, a.cursor, a.mob.position(), goal, reason,
                a.nextRequestCause == 0 ? r.cause : a.nextRequestCause) : 0;
        long prep = System.nanoTime();
        BlockPos centre = a.mob.blockPosition();
        PathNavigationRegion region;
        try { region = new PathNavigationRegion(level, centre.offset(-13, -4, -13), centre.offset(13, 4, 13)); }
        catch (RuntimeException error) {
            if (metrics.enabled()) localRefusal(a, tick, request, 0, 0, "REGION_PREPARE_EXCEPTION",
                    LocalPathTrace.failure("REGION_PREPARE_EXCEPTION"), System.nanoTime() - prep, Map.of());
            throw error;
        }
        long preparation = System.nanoTime() - prep;
        g.localPrepareNs += preparation;
        var goals = Set.of(goal);
        net.minecraft.world.level.pathfinder.Path found = null;
        boolean returned = false;
        long pathId = 0;
        prep = System.nanoTime();
        try {
            found = finder.findPath(region, a.mob, goals, LOCAL_RANGE, FINDER_ACCURACY, 1.0F);
            returned = true;
        } finally {
            long elapsed = System.nanoTime() - prep;
            g.costs.add(Check.PATH_FINDER, elapsed);
            String result = !returned ? "EXCEPTION" : found == null ? "NULL" : found.canReach() ? "REACHED" : "PARTIAL";
            nav(a, tick, "PATHFINDER", result, goal, elapsed, found == null ? null : found.getNodeCount(), null);
            if (metrics.enabled()) {
                pathId = trace.search(tick, a.scope(), request, result, found, elapsed, preparation, FINDER_ACCURACY);
                if (!returned) localRefusal(a, tick, request, pathId, 0, "FINDER_EXCEPTION", LocalPathTrace.failure("FINDER_EXCEPTION"), elapsed, Map.of());
            }
        }
        var verdict = LocalPathTrace.finderVerdict(found, goal, metrics.enabled());
        if (probe != null) { closeBreachProbe(a, view, tick, goal, found, request, pathId, verdict); return; }
        if (verdict.reason() != null) {
            if (bypass != WaveBypassJoin.Step.NONE) {
                refuseBypass(a, tick, request, pathId, 0, "NULL_PARTIAL_OR_WRONG_END", verdict.reason(), verdict.elapsedNs());
                return;
            }
            failedPath(a, tick, "NULL_PARTIAL_OR_WRONG_END", goal, 0, found, request, pathId, 0,
                    verdict.reason(), verdict.elapsedNs(), attempt, false, afterOpening);
            if (groupOpening) g.collective.finishMember(a.id);
            if (!afterOpening && (verdict.reason().equals("NO_PATH") || verdict.reason().equals("PARTIAL_PATH"))) {
                breachFailure(a, view, tick, goal);
                noteCollectiveRefusal(a, view, tick, goal);
                if (verdict.reason().equals("PARTIAL_PATH")) considerBypass(a, view, tick, targetCursor, found);
            }
            return;
        }
        a.pendingPath = new DeferredPath(found, a.cursor, targetCursor, g.revision, request, pathId, attempt, afterOpening, groupOpening, bypass);
        checkFound(a, nav, view, tick);
    }

    private void closeBreachProbe(Actor a, MarchWindow.View view, long tick, BlockPos goal,
                                  net.minecraft.world.level.pathfinder.Path path, long request, long pathId,
                                  LocalPathTrace.FinderVerdict verdict) {
        String reason;
        boolean refused;
        long checkId = 0, ns = verdict.elapsedNs();
        if (verdict.reason() == null) {
            var audit = trace.begin(Stage.NEW, a.group.number, a.slot);
            long start = System.nanoTime();
            var result = remaining(a, path, view, Check.NEW_PATH, false, audit).check();
            ns = System.nanoTime() - start;
            a.group.validationNs += ns;
            a.group.validations++;
            if (metrics.enabled()) checkId = trace.checked(tick, a.scope(), Stage.NEW, audit, result, ns, request, pathId, 0,
                    audit == null ? Map.of() : checkContext(a, a.group.routeEvent, a.cursor, a.group.trail.size()),
                    audit == null ? -1 : path.getNextNodeIndex(), audit == null ? 0 : path.getNodeCount());
            reason = result == FlatTerrain.Check.OK ? "BREACH_DIAGNOSTIC_REACHED" : result.name();
            refused = result == FlatTerrain.Check.BLOCKED;
        } else {
            reason = "NULL_PARTIAL_OR_WRONG_END";
            refused = "NO_PATH".equals(verdict.reason()) || "PARTIAL_PATH".equals(verdict.reason());
        }
        if (metrics.enabled()) localRefusal(a, tick, request, pathId, checkId, reason,
                verdict.reason() == null ? null : LocalPathTrace.failure(verdict.reason()), ns, Map.of());
        if (refused) breachFailure(a, view, tick, goal);
        else a.breach.pause();  // complete/unready is not a diagnostic refusal, nor may it authorize work
        hold(a, tick, "BREACH_DIAGNOSTIC_WAIT");
    }

    private void checkFound(Actor a, MarchNavigation nav, MarchWindow.View view, long tick) {
        var pending = a.pendingPath;
        var g = a.group;
        var r = a.recovery;
        var found = pending.path();
        int targetCursor = pending.targetCursor();
        var goal = pending.bypass() == WaveBypassJoin.Step.APPROACH ? a.bypass.pending.anchor() : waypoint(g, targetCursor);
        long request = pending.request(), pathId = pending.pathId();
        var attempt = pending.attempt();
        var audit = trace.begin(Stage.NEW, g.number, a.slot);
        long validate = System.nanoTime();
        var plan = remaining(a, found, view, Check.NEW_PATH, true, audit);
        var check = plan.check();
        long elapsed = System.nanoTime() - validate;
        g.validationNs += elapsed;
        g.validations++;
        long checkId = 0;
        if (metrics.enabled()) {
            var context = audit == null ? Map.<String, Object>of() : checkContext(a, g.routeEvent, targetCursor, g.trail.size());
            if (audit != null) {
                context.put("window_epoch", view.epoch());
                context.put("route_cursor", a.cursor);
                context.put("target_route_cursor", targetCursor);
            }
            checkId = trace.checked(tick, a.scope(), Stage.NEW, audit, check, elapsed, request, pathId, 0, context,
                    audit == null ? -1 : found.getNextNodeIndex(), audit == null ? 0 : found.getNodeCount());
        }
        if (check == FlatTerrain.Check.UNKNOWN || check == FlatTerrain.Check.WINDOW || check == FlatTerrain.Check.NOT_TICKING) {
            if (a.order != null) { discardSearch(a, tick, "DEFERRED_UPGRADE_UNREADY", checkId); return; }
            // Retry this exact unassigned Path's live validation, never the finder. Its request stays open.
            a.nextSearch = tick + RETRY;
            r.waiting = true;
            a.breach.pause();
            hold(a, tick, "WAIT_NEW_" + check);
            return;
        }
        if (g.journey != null && check == FlatTerrain.Check.HEIGHT && waitSurfaceLanding(a, view, tick, null)) return;
        a.pendingPath = null;
        r.waiting = false;
        if (check != FlatTerrain.Check.OK) {
            if (pending.bypass() != WaveBypassJoin.Step.NONE) {
                refuseBypass(a, tick, request, pathId, checkId, check.name(), null, elapsed);
                return;
            }
            failedPath(a, tick, check.name(), goal, elapsed, found, request, pathId, checkId, null, elapsed,
                    attempt, check == FlatTerrain.Check.BLOCKED, pending.afterOpening());
            if (pending.groupOpening()) g.collective.finishMember(a.id);
            if (!pending.afterOpening() && check == FlatTerrain.Check.BLOCKED) {
                breachFailure(a, view, tick, goal);
                var prior = a.collectiveObstruction;
                var obstacle = plan.obstruction();
                if (prior != null && obstacle != null &&
                        (prior.section().xAxis() ? obstacle.getX() : obstacle.getZ()) == prior.section().plane())
                    noteCollectiveRefusal(a, view, tick, goal);
            }
            return;
        }
        var o = new Order(found, a.cursor, targetCursor, g.revision, view.epoch(), g.routeEvent, g.trail.size());
        o.approach = pending.bypass() == WaveBypassJoin.Step.APPROACH;
        var step = nav.step(found, plan.targetIndex(), tick);
        if (a.order != null) drop(a, tick, "RECOVERY_REPLACED", checkId);
        long installing = System.nanoTime();
        boolean accepted = nav.install(found, a.lagging ? march.catchUpSpeed() : march.speed()) && nav.getPath() == found && !found.isDone()
                && found.getNextNodeIndex() == step.cursor() && o.sameNodes();
        long installNs = System.nanoTime() - installing;
        g.installNs += installNs;
        if (!accepted) {
            nav.stop();
            if (pending.bypass() != WaveBypassJoin.Step.NONE) {
                refuseBypass(a, tick, request, pathId, checkId, "NATIVE_INSTALL_REFUSED", null, installNs);
                return;
            }
            failedPath(a, tick, "NATIVE_INSTALL_REFUSED", goal, 0, found, request, pathId, checkId, "NATIVE_INSTALL_REFUSED", installNs, attempt, false, pending.afterOpening());
            if (pending.groupOpening()) g.collective.finishMember(a.id);
            return;
        }
        a.order = o;
        if (metrics.enabled()) o.assignment = metrics.event(tick, a.scope(), Kind.PATH_ASSIGN, causes(request, pathId, checkId),
                Map.of("request_id", request, "path_id", pathId, "elapsed_ns", installNs, "length_blocks", o.length,
                        "next_node_index_observed", found.getNextNodeIndex()));
        if (o.approach) {
            // Checked physical drive only: no route credit, N2 budget reset, or breach report.
            a.bypass.installed();
            g.issues++;
            nav(a, tick, "ISSUE", "N5_BYPASS_APPROACH", goal, installNs, found.getNodeCount(), o.length);
            nav.authorize(step);
            r.authorized = tick;
            resume(a);
            return;
        }
        if (pending.bypass() == WaveBypassJoin.Step.REJOIN) a.bypass.finish();
        if (pending.groupOpening()) {
            GroupBreachTrace.emit(metrics, g.scope(), g.collective, tick, "LOCAL_RESUMED", "CHECKED_PATH_ASSIGNED",
                    null, -1, a.id, o.assignment, Map.of());
            g.collective.finishMember(a.id);
        } else if (pending.afterOpening()) breachTrace(a).emit(a.breach, tick, "LOCAL_RESUMED", "CHECKED_PATH_ASSIGNED", null, -1, o.assignment, Map.of());
        a.collectiveObstruction = null; a.collectiveReport = null;
        a.breach.retryIssued = false;
        a.breach.pause();
        a.failures = 0;
        a.lastUsefulMotion = tick;
        a.motionTicks = 0;
        g.issues++;
        nav(a, tick, "ISSUE", null, goal, installNs, found.getNodeCount(), o.length);
        nav.authorize(step);
        r.authorized = tick;
        if (targetCursor > a.cursor) recoveryEvent(metrics, a, tick, "RECOVERY_ASSIGNED", "FORWARD_POINT_" + targetCursor, o.assignment);
        resume(a);
    }

    private void discardSearch(Actor a, long tick, String reason, long cause) {
        var pending = a.pendingPath;
        if (pending == null) return;
        a.pendingPath = null;
        if (pending.afterOpening()) a.breach.retryIssued = false;
        if (pending.groupOpening()) a.group.collective.finishMember(a.id);
        if (pending.bypass() != WaveBypassJoin.Step.NONE) a.bypass.finish();
        metrics.event(tick, a.scope(), Kind.PATH_REFUSAL, causes(pending.request(), pending.pathId(), cause),
                Map.of("request_id", pending.request(), "path_id", pending.pathId(), "reason", reason));
    }

    private BlockPos waypoint(Group group, int cursor) {
        return group.journey == null ? terrain.at(group.trail.get(cursor)) : group.journey.point(cursor);
    }

    static boolean nativeAreaReady(BlockPos centre, Set<Chunk> allowed, java.util.function.Predicate<Chunk> ready) {
        for (int z = (centre.getZ() - 13) >> 4; z <= (centre.getZ() + 13) >> 4; z++)
            for (int x = (centre.getX() - 13) >> 4; x <= (centre.getX() + 13) >> 4; x++) {
                var c = new Chunk(x, z);
                if (!allowed.contains(c) || !ready.test(c)) return false;
            }
        return true;
    }

    private boolean goalReady(Actor a, MarchWindow.View view, Cell point) {
        BlockPos goal = terrain.at(point);
        if (goal == null) return false;
        Chunk chunk = MarchWindow.chunk(goal);
        return a.mob.distanceToSqr(Vec3.atBottomCenterOf(goal)) <= LOCAL_RANGE * LOCAL_RANGE
                && view.allowed().contains(chunk) && window.ready(chunk);
    }

    private Map<String, Object> checkContext(Actor a, long route, int cursor, int points) {
        long start = System.nanoTime();
        AABB box = a.mob.getBoundingBox();
        var context = LocalPathTrace.box(box, a.mob.getBbWidth(), a.mob.getBbHeight(), a.mob.position());
        context.put("slot", a.slot);
        context.put("route", LocalPathTrace.route(route, cursor, points));
        context.put("route_cursor", cursor);
        context.put("previous_post_horizontal_collision", observed(a.collided));
        context.put("previous_post_tick", a.posts == 0 ? WaveMetrics.NOT_OBSERVED : a.postTick);
        metrics.chargeTrace(System.nanoTime() - start);
        return context;
    }

    private long localRefusal(Actor a, long tick, long request, long search, long check, String reason,
                              Map<String, Object> failure, long ns, Map<String, Object> extra) {
        var data = new LinkedHashMap<>(extra);
        data.put("request_id", request); data.put("reason", reason); data.put("elapsed_ns", ns);
        if (failure != null) data.put("first_failure", failure);
        a.nextRequestReason = "RETRY_" + reason;
        return a.nextRequestCause = metrics.event(tick, a.scope(), Kind.PATH_REFUSAL, causes(search, check, request), data);
    }

    private LocalSweep.Plan remaining(Actor a, net.minecraft.world.level.pathfinder.Path path, MarchWindow.View view,
                                      Check kind, boolean moving, LocalSweep.Audit audit) {
        long start = System.nanoTime();
        try { return terrain.remaining(a.mob, path, view.allowed(), moving, audit); }
        finally { a.group.costs.add(kind, System.nanoTime() - start); }
    }

    private void failedPath(Actor a, long tick, String why, BlockPos goal, long ns, net.minecraft.world.level.pathfinder.Path path,
                            long request, long pathId, long checkId, String extraCondition, long elapsed,
                            WaveRecovery.Attempt attempt, boolean block, boolean afterOpening) {
        refusal(a, tick, why, goal, ns, path == null ? null : path.getNodeCount());
        if (a.order == null) hold(a, tick, "PATH_REFUSED");
        long refused = metrics.enabled() ? localRefusal(a, tick, request, pathId, checkId, why,
                extraCondition == null ? null : LocalPathTrace.failure(extraCondition), elapsed, Map.of()) : 0;
        if (afterOpening) a.breach.retryIssued = false;
        else localFailure(metrics, a, tick, why, refused, attempt, block);
    }

    static void localFailure(WaveMetrics metrics, Actor a, long tick, String why, long refused, WaveRecovery.Attempt attempt, boolean block) {
        startRecovery(metrics, a, tick, why, refused, block);
        a.recovery.tried.add(attempt);
    }

    static void countRefusal(WaveMetrics metrics, Actor a, String why) {
        a.failures++;
        if (metrics.enabled()) a.traceRefusals++;
        a.group.refusals++;
        a.group.reject.merge(why, 1L, Long::sum);
    }

    private void refusal(Actor a, long tick, String why, BlockPos goal, long ns, Integer nodes) {
        countRefusal(metrics, a, why);
        nav(a, tick, "REFUSE", why, goal, ns, nodes, null);
    }

    private long drop(Actor a, long tick, String why, long cause) {
        if (a.order == null) return 0;
        a.mob.getNavigation().stop();
        a.group.drops++;
        nav(a, tick, "DROP", why, a.order.path.getTarget(), null, a.order.nodes.size(), a.order.length);
        long id = metrics.enabled() ? metrics.event(tick, a.scope(), Kind.PATH_DROP, causes(cause),
                Map.of("assignment_id", a.order.assignment, "reason", why)) : 0;
        a.nextRequestReason = "AFTER_DROP_" + why;
        a.nextRequestCause = id;
        a.order = null;
        return id;
    }

    private static void resume(Actor a) {
        a.surfaceLandingSince = WaveRecovery.NEVER;
        a.reason = "MOVE";
        a.mob.wavePause(false);
    }

    private void hold(Actor a, long tick, String why) {
        if (!why.equals(a.reason)) {
            event(tick, a.group.number, a.id, "HOLD", why);
            if (!a.mob.wavePaused()) a.holds++;
        }
        a.group.holdTicks.merge(why, 1L, Long::sum);
        a.reason = why;
        a.motionTicks = 0;
        a.mob.wavePause(true);
    }

    private RouteWork route(Group g, Cell source, long tick, boolean rebuild, long request) {
        if (g.journey != null) return g.journey.install(metrics, g, origin, tick, request, false, null);
        return route(metrics, g, source, targetBlock, tick, rebuild, request, terrain::survey,
                (a, next) -> false, groupRoutePlanner, NativeGroupRoute.MINECRAFT);
    }

    static RouteWork route(WaveMetrics metrics, Group g, Cell source, BlockPos goal, long tick, boolean rebuild,
                           long request, Supplier<FlatGroupRoute.Snapshot> survey) {
        return route(metrics, g, source, goal, tick, rebuild, request, survey, (a, next) -> false);
    }

    static List<Cell> forwardTrail(Group g, List<Cell> suffix, ForwardJoin join) {
        int anchor = g.frontier;
        if (suffix.size() < 2 || anchor >= g.trail.size() - 1 || !g.trail.get(anchor).equals(suffix.getFirst())) return List.of();
        var graft = new ArrayList<>(g.trail.subList(0, anchor + 1));
        graft.addAll(suffix.subList(1, suffix.size()));
        if (graft.equals(g.trail) || new HashSet<>(graft).size() != graft.size()) return List.of();
        Cell first = suffix.get(1), from = suffix.getFirst(), old = g.trail.get(anchor + 1);
        for (Actor a : g.members) if (a.outcome == Outcome.IN_FLIGHT) {
            int goal = a.order == null ? a.cursor : a.order.targetCursor;
            if (a.cursor > anchor + 1 || goal > anchor + 1) return List.of();
            if (goal <= anchor && a.cursor <= anchor || old.equals(first)) continue;
            if (a.lastPosition == null || !a.readyForMove) return List.of();
            // Compare against the old forward axis at the splice. No reassignment to a point
            // behind the actor, even if a candidate's closest waypoint would happen to be there.
            if ((first.x() + .5 - a.lastPosition.x) * (old.x() - from.x())
                    + (first.z() + .5 - a.lastPosition.z) * (old.z() - from.z()) < -1e-6 || !join.permits(a, first)) return List.of();
        }
        return List.copyOf(graft);
    }

    static RouteWork route(WaveMetrics metrics, Group g, Cell source, BlockPos goal, long tick, boolean rebuild,
                           long request, Supplier<FlatGroupRoute.Snapshot> survey, ForwardJoin join) {
        // Historical fixtures exercise the pre-N3 v3 profile without a planner declaration.
        return route(metrics, g, source, goal, tick, rebuild, request, survey, join, null, NativeGroupRoute.MINECRAFT);
    }

    static RouteWork route(WaveMetrics metrics, Group g, Cell source, BlockPos goal, long tick, boolean rebuild,
                           long request, Supplier<FlatGroupRoute.Snapshot> survey, ForwardJoin join,
                           GroupRoutePlanner planner, NativeGroupRoute.SearchCore nativeSearch) {
        g.routeExceptionEvent = 0;
        long start = System.nanoTime();
        FlatGroupRoute.Snapshot map;
        try { map = survey.get(); }
        catch (RuntimeException error) {
            g.routeExceptionEvent = GroupDecisionTrace.searchException(metrics, g, tick, request, false, System.nanoTime() - start, 0);
            throw error;
        }
        long mapNs = System.nanoTime() - start;
        g.mapNs += mapNs;
        if (metrics.enabled()) routeRow(metrics, g, tick, "MAP", null, new BlockPos(source.x(), goal.getY(), source.z()), mapNs, null, null);
        var audit = metrics.recordingEvents() ? new FlatGroupRoute.Audit() : null;
        start = System.nanoTime();
        var target = FlatTerrain.cell(goal);
        GroupRouteChoice.Choice choice;
        try { choice = GroupRouteChoice.plan(planner == null ? GroupRoutePlanner.TSU : planner, map, source, target,
                TARGET_CLEARANCE, WaveRules.MAP_BUDGET, WaveRules.MAX_LEG, audit, nativeSearch); }
        catch (RuntimeException error) {
            g.routeExceptionEvent = GroupDecisionTrace.searchException(metrics, g, tick, request, true, mapNs, System.nanoTime() - start);
            throw error;
        }
        long routeNs = System.nanoTime() - start;
        g.routeNs += routeNs;
        g.routeVisits += choice.visited();
        var result = choice.last();
        String status = result.status(), kind = rebuild ? "REBUILD" : "ROUTE";
        long commitNs = 0;
        long commitStart = audit == null ? 0 : System.nanoTime();
        List<Cell> pointsToInstall = !result.found() ? List.of() : rebuild ? forwardTrail(g, result.points(), join) : result.points();
        if (result.found() && pointsToInstall.isEmpty()) status = "FOUND_NOT_COMMITTED";
        g.routeStatus = status;
        long graftNs = audit == null ? 0 : System.nanoTime() - commitStart;
        long selection = planner == null ? 0 : GroupDecisionTrace.selection(metrics, g, tick, request, planner, source, goal,
                rebuild, status, choice, mapNs, routeNs);
        if (!pointsToInstall.isEmpty()) {
            commitStart = audit == null ? 0 : System.nanoTime();
            g.trail = pointsToInstall;
            g.lengthAt = new double[g.trail.size()];
            for (int i = 1; i < g.lengthAt.length; i++) g.lengthAt[i] = g.lengthAt[i - 1] + WaveRules.distance(g.trail.get(i - 1), g.trail.get(i));
            g.length = g.lengthAt[g.lengthAt.length - 1];
            g.revision++;
            if (audit != null) commitNs = graftNs + System.nanoTime() - commitStart;
            routeRow(metrics, g, tick, kind, status, goal, routeNs, choice.visited(), g.length);
            if (metrics.recordingEvents()) {
                long copy = System.nanoTime();
                var points = g.trail.stream().map(c -> List.of(c.x(), goal.getY(), c.z())).toList();
                metrics.chargeTrace(System.nanoTime() - copy);
                g.routeEvent = metrics.event(tick, g.scope(), Kind.ROUTE_SNAPSHOT, causes(request, selection),
                        Map.of("revision", g.revision, "segments", Math.max(0, g.trail.size() - 1), "waypoints", points,
                                "length_blocks", g.length, "source", points.getFirst(), "goal", LocalSweep.xyz(goal)));
            } else {
                metrics.countAtLimit(Kind.ROUTE_SNAPSHOT);
                g.routeEvent = 0;
            }
        } else routeRow(metrics, g, tick, kind, status, goal, routeNs, choice.visited(), null);
        Map<String, Object> alternatives = Map.of();
        if (audit != null && result.engine() == GroupRouteChoice.Engine.TSU && metrics.recordingEvents()) {
            long copy = System.nanoTime();
            alternatives = Map.of("strategy", "CARDINAL_BFS_ON_SURVEY", "source", List.of(source.x(), goal.getY(), source.z()),
                    "goal", LocalSweep.xyz(goal), "clearance_blocks", TARGET_CLEARANCE, "visit_limit", result.budget(),
                    "max_leg_blocks", WaveRules.MAX_LEG, "source_clearance", audit.source().name(), "goal_clearance", audit.goal().name(),
                    "neighbor_clearance_checks", Map.of("clear", audit.neighborChecks(FlatGroupRoute.Status.FOUND),
                            "closed", audit.neighborChecks(FlatGroupRoute.Status.CLOSED), "unknown", audit.neighborChecks(FlatGroupRoute.Status.UNKNOWN)));
            metrics.chargeTrace(System.nanoTime() - copy);
        }
        return new RouteWork(status, choice.visited(), mapNs, routeNs, commitNs, selection, alternatives);
    }

    private static void routeRow(WaveMetrics metrics, Group g, long tick, String kind, String detail, BlockPos goal,
                                 long ns, Integer count, Double length) {
        if (metrics.enabled()) metrics.row(File.NAVIGATION, tick, g.number, null, kind, detail, goal.getX(), goal.getY(), goal.getZ(),
                ns, count, length, null, g.revision);
    }

    void post(Biter mob, long tick) {
        var a = actors.get(mob.getUUID());
        if (a == null || a.outcome != Outcome.IN_FLIGHT || a.mob != mob || mob.level() != level || a.postTick == tick) return;
        window.entityPost(mob.chunkPosition());
        Vec3 position = mob.position();
        var nav = (MarchNavigation) mob.getNavigation();
        boolean powered = powered(a);
        if (a.deployment == null) {
            observeDrive(metrics, a, tick, position, nav, powered);
            swarmRecovery.post(a,tick,position);
        } else a.deployment.observe(tick, a.postTick, a.lastPosition, position, nav.flowAt(tick), powered, mob.onGround());
        if (a.lastPosition != null && a.postTick == tick - 1 && a.correction.corrected!=tick) {
            double d = position.distanceTo(a.lastPosition);
            a.speed = d;
            a.traffic.add(d);
            if (chunkAt(a.lastPosition.x) != chunkAt(position.x) || chunkAt(a.lastPosition.z) != chunkAt(position.z)) {
                a.chunkCrossings++;
                event(tick, a.group.number, a.id, "CHUNK_CROSS", chunkAt(position.x) + ":" + chunkAt(position.z));
            }
            if (!mob.wavePaused()) {
                a.motionTicks++;
                if (d >= .035) a.lastUsefulMotion = tick;
                a.slow = d < .020 ? a.slow + 1 : 0;
                if (a.slow == 5) { a.stops++; event(tick, a.group.number, a.id, "MOTION_STOP", "5 consecutive slow POSTs while driving"); }
            } else a.slow = 0;
        } else {
            a.speed = null;
            a.slow = 0;
        }
        a.lastPosition = position;
        if (a.deployment == null) {
            a.progress = progress(a);
            if (metrics.enabled()) a.progressObserved(tick, a.correction.corrected==tick ? "SWARM_CORRECTION" : "POST_PROJECTION");
        }
        a.postTick = tick;
        a.posts++;
        a.health = mob.getHealth();
        a.collided = mob.horizontalCollision;
        if (mob.horizontalCollision) a.collisionPosts++;
        if (a.lagging) a.lagPosts++;
        if (metrics.full() || (metrics.enabled() && (a.posts == 1 || tick % 20 == 0))) actorRow(a, tick, "POST");
    }

    private static void observeDrive(WaveMetrics metrics, Actor a, long tick, Vec3 position, MarchNavigation nav, boolean powered) {
        var o = a.order;
        var flow = nav.flowAt(tick);
        a.swarm.observe(tick,flow,powered && a.postTick==tick-1,position);
        if (a.surfaceJoin != null) a.surfaceJoin.observe(tick, flow == null ? null : flow.from(), position,
                powered && flow != null && a.postTick == tick - 1 && a.surfaceJoin.goal().equals(flow.to()));
        if (a.group.journey != null) a.landing.post(tick, a.group.revision, a.cursor, a.lastPosition, position,
                flow == null ? null : flow.to(), powered && flow != null && a.postTick == tick - 1);
        // Only this frame's one-shot ordinary permit can confirm a flow gate, not a recovery JOIN.
        boolean consumed = flow != null && flow == a.flowPermit && a.postTick == tick - 1;
        a.flowPermit = null;
        a.flow.observe(tick, consumed, powered, consumed ? flow.from() : null, position,
                consumed ? flow.to() : null, a.mob.getBbWidth());
        if (flow != null && a.flow.forwardRun > 0) a.earnedProgress = Math.max(a.earnedProgress, progress(a, position));
        var path = nav.getPath();
        int node = o != null && path == o.path && !path.isDone() ? path.getNextNodeIndex() : -1;
        Vec3 wanted = node < 0 ? null : path.getEntityPosAtNode(a.mob, node);
        motionEvidence(metrics, a, tick, position, nav.driveAt(tick), powered, node, wanted);
    }

    static void motionEvidence(WaveMetrics metrics, Actor a, long tick, Vec3 position, MarchNavigation.Drive drive,
                               boolean powered, int node, Vec3 wanted) {
        var o = a.order;
        double forward = progress(a, position);
        if (a.recovery.observe(tick, a.lastPosition != null && a.postTick == tick - 1, drive, powered, o, node, wanted,
                a.lastPosition, position, forward - a.progress)) {
            if (o != null && o.approach) return;
            a.earnedProgress = Math.max(a.earnedProgress, forward);
            if (o != null && a.cursor == o.targetCursor && a.recovery.usefulRun >= WaveRecovery.FORWARD_SAMPLES)
                closeRecovery(metrics, a, tick, "CONTROLLED_PROGRESS_RESUMED", o.assignment);
        }
    }

    private static int chunkAt(double position) { return ((int) Math.floor(position)) >> 4; }
    private boolean fresh(Actor a, long tick) { return a.postTick == tick - 1; }

    void leave(Biter mob, long tick) {
        var a = actors.get(mob.getUUID());
        if (a == null || a.mob != mob || a.clearInProgress || a.outcome != Outcome.IN_FLIGHT) return;
        var why = mob.getRemovalReason();
        if (why != null) end(a, why == Entity.RemovalReason.KILLED ? Outcome.DEAD : Outcome.LOST, tick, why.name());
    }

    void end(Actor a, Outcome result, long tick, String why) { end(a, result, tick, why, 0); }

    private void end(Actor a, Outcome result, long tick, String why, long cause) {
        if (a.outcome != Outcome.IN_FLIGHT) return;
        a.outcome = result;
        a.outcomeTick = tick;
        a.reason = why;
        cancelBreach(a, tick, why);
        a.group.collective.finishMember(a.id);
        if (a.group.collective.work.working && a.id.equals(a.group.collective.worker)) stopCollective(a.group, a, tick, why);
        drop(a, tick, why, cause);
        discardSearch(a, tick, "DEFERRED_ORDER_ENDED", cause);
        closeRecovery(metrics, a, tick, why, cause);
        if (a.deployment != null) a.deployment.permit = null;
        if (result == Outcome.ARRIVED) {
            boolean combat = DEPLOY_COMBAT.equals(why), machine = DEPLOY_MACHINE.equals(why);
            if (combat) a.group.deployCombatCount++;
            else {
                if (DEPLOY_POSITION.equals(why)) a.group.deployPositionCount++;
                if (machine) {
                    a.group.deployMachineCount++;
                    a.group.deploy.release(a.slot); // Any old deployGoal was only an intent.
                }
                var arrival = WaveArrival.start(a.id, id, a.group.number);
                if (ledger.owns(a.mob, arrival)) a.mob.beginWaveArrival(arrival);
            }
            // A transfer is witnessed in PRE, not a personal position reached in POST.
            long arrivalTick = combat || machine ? tick : a.postTick;
            if (a.group.firstArrival == null) a.group.firstArrival = arrivalTick;
            a.group.lastArrival = arrivalTick;
        }
        a.mob.waveMarch(false);
        if (result != Outcome.ARRIVED && a.deployment != null) raid.leave(a);
        event(tick, a.group.number, a.id, result.name(), why);
        actorRow(a, tick, "TERMINAL");
        long terminal = memberState(a, tick, why,
                result == Outcome.ARRIVED && a.deployment == null ? a.arrivalCheckId : cause);
        if (a.group.count(Outcome.IN_FLIGHT) == 0) {
            waveRow(a.group, tick, "TERMINAL", why);
            cancelRebuild(metrics, a.group, tick, why, terminal);
        }
    }

    boolean arrivalTailInFlight(UUID member, WaveArrival arrival) {
        if (!active()) return false;
        var a = actors.get(member);
        // Identity, not the old entity object: an arrived biter can unload and reload while its tail marches.
        if (a == null || a.outcome != Outcome.ARRIVED || !arrival.matches(member, id, a.group.number)) return false;
        for (Actor other : a.group.members) if (other.outcome == Outcome.IN_FLIGHT) return true;
        return false;
    }

    int stopFuture(long tick) { return stopFuture(tick, "OP_STOP"); }

    int stopFuture(long tick, String reason) {
        if (!birthPending()) return stopOrders(tick);
        int before = canceled;
        abort(tick, reason);
        return canceled - before;
    }

    private int stopOrders(long tick) {
        int stopped = schedule.stop();
        canceled += stopped;
        if (stopped > 0) event(tick, 0, null, "STOP_FUTURE", Integer.toString(stopped));
        return stopped;
    }

    void abort(long tick, String reason) {
        endReason = reason;
        try {
            boolean birthCanceled = birth != null && birth.cancel(reason);
            stopOrders(tick);
            if (birthCanceled) event(tick, 0, null, "FIRST_BIRTH_CANCELED", reason);
            for (var a : actors.values()) end(a, Outcome.ABORTED, tick, reason);
        } finally {
            if (active()) finishMarch(tick, reason);
        }
    }

    private void finishMarch(long tick, String reason) {
        for (var g : groups) cancelRebuild(metrics, g, tick, reason, 0);
        try { window.closeRequests(metrics, tick, reason); }
        finally { window.releaseAll(metrics, tick); }
        activeEnd = Math.max(activeStart, tick);
        endReason = reason;
        event(tick, 0, null, "MARCH_END", reason);
        if (!metrics.enabled()) closed = true;
    }

    boolean active() { return activeEnd == Long.MIN_VALUE; }
    boolean observesChunks(long tick) { return !closed && (active() || tick <= activeEnd); }
    boolean closed() { return closed; }
    int inFlight() { return (int) actors.values().stream().filter(a -> a.outcome == Outcome.IN_FLIGHT).count(); }
    int activeWaves() { return (int) groups.stream().filter(g -> g.count(Outcome.IN_FLIGHT) > 0).count(); }

    void sample(WaveMetrics.Sample s, long ringCost) {
        if (closed || s.tick() < activeStart) return;
        long t = s.tick();
        var phase = active() || t <= activeEnd ? WaveMetrics.Phase.ACTIVE : WaveMetrics.Phase.AFTER;
        if (phase == WaveMetrics.Phase.ACTIVE) {
            long start = System.nanoTime();
            window.sample(metrics, t);
            chunkObservationNs += System.nanoTime() - start;
        } else afterSamples++;
        metrics.tick(phase, s, ringCost, level.getServer().getLevel(level.dimension()) == level ? level.players().size() : null);
        metrics.flush();
        if (afterSamples >= WaveRules.BASELINE) close(t, false);
    }

    void close(long tick, boolean truncated) {
        if (closed) return;
        if (active()) abort(tick, "SERVER_OR_LEVEL_STOP");
        if (closed) return; // OFF
        var summary = new LinkedHashMap<String, Object>();
        summary.put("runId", id.toString());
        summary.put("reason", endReason);
        summary.put("lastActiveTickBoundary", activeEnd);
        summary.put("closedTick", tick);
        summary.put("afterTruncated", truncated || afterSamples < WaveRules.BASELINE);
        summary.put("futureCanceled", canceled);
        summary.put("skippedWaves", skipped);
        summary.put("outcomes", outcomes(actors.values()));
        summary.put("waves", groups.stream().map(Group::summary).toList());
        summary.put("members", actors.values().stream().map(Actor::summary).toList());
        var cost = new WaveCosts();
        for (var group : groups) cost.include(group.costs);
        summary.put("checkTimings", cost.summary());
        summary.put("movement", movement(actors.values()));
        summary.put("chunks", window.summary());
        var cache = Waves.surveyCache(level);
        if (cache != null) summary.put("dimensionSurveyCacheTotals", cache.totals());
        summary.put("partialMovementWindowTicks", partialWindowTicks);
        if (birth != null) summary.put("firstBirth", birth.status());
        summary.put("ownedUuidsNotYetConfirmedRemoved", ledger.size());
        summary.put("monitorMeasuredNs", monitorNs);
        summary.put("postTickChunkObservationInclusiveNs", chunkObservationNs);
        metrics.finish(summary);
        closed = true;
    }

    void monitorCharge(long nanos) { monitorNs += nanos; }

    private void waveRow(Group g, long tick, String event, String reason) {
        if (!metrics.enabled()) return;
        metrics.row(File.WAVES, tick, g.number, event, reason, g.members.size(), g.count(Outcome.ARRIVED), g.count(Outcome.DEAD),
                g.count(Outcome.IN_FLIGHT), g.count(Outcome.LOST), g.count(Outcome.ABORTED), g.cleared(), g.firstArrival, g.lastArrival,
                g.leader == null ? null : g.leader.id, g.stretch, g.revision == 0 ? null : g.length);
        metrics.event(tick, new WaveMetrics.Scope(g.number, null, null), Kind.WAVE_SAMPLE, List.of(), Map.of(
                "event", event, "reason", observed(reason), "outcomes", Map.copyOf(outcomes(g.members)), "cleared", g.cleared(),
                "leader", observed(g.leader == null ? null : g.leader.id), "stretch_blocks", g.stretch,
                "route_length_blocks", observed(g.revision == 0 ? null : g.length)));
    }

    private long memberState(Actor a, long tick, String reason, long cause) {
        return metrics.enabled() ? metrics.event(tick, a.scope(), Kind.MEMBER_STATE, causes(cause), Map.of(
                "slot", a.slot, "state", a.outcome, "reason", reason, "last_actual_post_tick", observed(a.posts == 0 ? null : a.postTick))) : 0;
    }

    private void actorRow(Actor a, long tick, String note) {
        if (!metrics.enabled()) return;
        long start = System.nanoTime();
        var p = a.lastPosition;
        Object[] fields = {tick, a.group.number, a.id, a.outcome + ":" + a.reason, p == null ? null : p.x,
                p == null ? null : p.y, p == null ? null : p.z, a.health, a.speed, a.traffic.samples == 0 ? null : a.traffic.distance,
                p == null ? null : a.progress, a.cursor, a.posts, a.collided, a.stops, a.stuck,
                p == null ? null : chunkAt(p.x), p == null ? null : chunkAt(p.z), note,
                a.posts == 0 ? null : a.postTick, a.group.leader == a};
        metrics.charge(System.nanoTime() - start);
        metrics.row(File.MOBS, fields);
        if (note.equals("POST")) {
            var data = new LinkedHashMap<String, Object>();
            data.put("slot", a.slot); data.put("position", LocalSweep.xyz(p)); data.put("health", a.health);
            data.put("horizontal_collision", a.collided); data.put("route_progress_blocks", a.progress); data.put("route_cursor", a.cursor);
            data.put("observed_speed_blocks_per_tick", observed(a.speed)); data.put("movement_state", a.reason);
            var nav = (MarchNavigation)a.mob.getNavigation();
            var flow = nav.flowAt(tick);
            if (flow == null) data.put("march_drive", observed(nav.driveAt(tick)));
            else data.put("flow_drive", Map.of("from", LocalSweep.xyz(flow.from()), "aim", LocalSweep.xyz(flow.to()),
                    "speed_multiplier", flow.speed()));
            data.put("earned_progress_blocks", a.earnedProgress);
            data.put("recovery_state", a.deployment != null ? "DEPLOY" : a.recovery.waiting ? "WAIT_DATA"
                    : a.recovery.exhausted ? "EXHAUSTED" : a.recovery.active() ? "RECOVERING" : "ON_TRAIL");
            if (a.deployment != null) data.put("phase", Phase.DEPLOY.name());
            data.put("route_revision", a.group.revision);
            data.put("route", LocalPathTrace.route(a.group.routeEvent, a.cursor, a.group.trail.size()));
            if (a.order != null && metrics.recordingEvents()) {
                var actual = a.mob.getNavigation().getPath();
                data.put("controller_assignment_id", a.order.assignment);
                data.put("same_path_object_as_assignment", actual == a.order.path);
                data.put("assigned_path_next_index_observed", actual == a.order.path ? actual.getNextNodeIndex() : NOT_APPLICABLE);
            }
            metrics.event(tick, a.scope(), Kind.MEMBER_POST, List.of(), data);
        }
    }

    private void nav(Actor a, long tick, String kind, String detail, BlockPos goal, Long ns, Integer count, Double length) {
        nav(a.group, a.id, tick, kind, detail, goal, ns, count, length, a.cursor);
    }

    private void nav(Group g, UUID actor, long tick, String kind, String detail, BlockPos goal, Long ns, Integer count, Double length, Integer cursor) {
        if (!metrics.full() && !(metrics.enabled() && actor == null)) return;
        metrics.row(File.NAVIGATION, tick, g.number, actor, kind, detail, goal == null ? null : goal.getX(), goal == null ? null : goal.getY(),
                goal == null ? null : goal.getZ(), ns, count, length, cursor, g.revision);
    }

    void event(long tick, int wave, UUID actor, String type, String detail) {
        if (metrics.enabled()) metrics.row(File.EVENTS, tick, wave == 0 ? null : wave, actor, type, detail);
    }

    boolean forceAlgorithm(ResourceLocation id) {
        if (!active()) return false;
        // Construct all instances first. No command mutates a consumed MOVE, cursor, or group path.
        var replacements = new java.util.LinkedHashMap<Group,MarchAlgorithms.Driver>();
        for (var g : groups) if (g.driver!=null && g.phase==Phase.MARCH && g.count(Outcome.IN_FLIGHT)>0)
            replacements.put(g,algorithms.create(id));
        replacements.forEach((g,driver)->g.driver=driver);
        return !replacements.isEmpty();
    }

    String algorithmStatus() {
        var text=new StringBuilder();
        for (var g:groups) if (g.driver!=null) text.append("; #").append(g.number).append(' ')
                .append(g.count(Outcome.IN_FLIGHT)==0 ? "ended" : g.phase.name()).append(' ').append(g.driver.id)
                .append(g.driver.failed ? " -> Classic (error)" : "").append(" accepted=").append(g.driver.accepted)
                .append('/').append(g.driver.proposed);
        return text.toString();
    }

    String status(long tick) {
        return String.format(Locale.ROOT, "run=%s %s; %s; next=%s; tickets=%d peak=%d; %s; cleanup=%d; telemetry %s",
                id, active() ? "ACTIVE" : closed ? "ENDED" : "AFTER", window.dimension,
                birthPending() ? "staging " + birth.status() : schedule.pending() ? Math.max(0, schedule.next() - tick) + "t" : "none",
                window.held.size(), window.peakHeld, countText(actors.values()), ledger.size(), metrics.sinkStatus())
                + (birth != null && !birthPending() ? "; first birth=" + birth.status() : "");
    }

    String stats(Integer wave) {
        Group g = wave == null ? null : groups.stream().filter(v -> v.number == wave).findFirst().orElse(null);
        if (wave != null && g == null) return "Wave " + wave + ": not issued (or canceled before birth)";
        if (g != null) return String.format(Locale.ROOT,
                "wave=%d %s skip=%s leader=%s first/last tick=%s/%s stretch/max=%s route=%s rev=%d; local request/issue/keep/refuse=%d/%d/%d/%d; %s; leader changes=%d; %s",
                g.number, countText(g.members), g.skip, g.leader == null ? null : g.leader.id, g.firstArrival, g.lastArrival,
                g.members.isEmpty() ? "n/a" : String.format(Locale.ROOT, "%.1f/%.1f", g.stretch, g.maxStretch),
                g.revision == 0 ? "n/a" : String.format(Locale.ROOT, "%.1f b", g.length),
                g.revision, g.requests, g.issues, g.reuses, g.refusals, finderText(g.costs.get(Check.PATH_FINDER)), g.leaderChanges,
                motionText(g.members));
        var finder = new WaveMetrics.Durations();
        for (var group : groups) finder.include(group.costs.get(Check.PATH_FINDER));
        return "series " + id + " " + countText(actors.values()) + " skipped=" + skipped + " future canceled=" + canceled
                + "; " + finderText(finder) + "; " + motionText(actors.values())
                + " tickets add/remove=" + window.acquired + "/" + window.released + " waits=" + window.waitTicks
                + " window=" + window.stateText() + " actual block ticks / participant POSTs=" + window.blockChunkTicks + "/" + window.observedPosts;
    }

    private static String finderText(WaveMetrics.Durations finder) {
        return finder.count == 0 ? "PathFinder count=0 (no timings)" : String.format(Locale.ROOT,
                "PathFinder count=%d total/mean/max ms=%.3f/%.3f/%.3f", finder.count, finder.total / 1e6, finder.mean() / 1e6, finder.max / 1e6);
    }

    private static String motionText(Iterable<Actor> actors) {
        var m = movement(actors);
        return "speed mean/min b/t=" + speedText(m.get("meanObservedSpeedBlocksPerTick")) + "/" + speedText(m.get("minObservedSpeedBlocksPerTick"))
                + "; slow stops=" + m.get("slowStopEpisodes") + " lagging members=" + m.get("membersEverLagging") + " stuck=" + m.get("stuckEpisodes");
    }

    private static String speedText(Object speed) { return speed == null ? "n/a" : String.format(Locale.ROOT, "%.3f", speed); }

    private static Map<String, Object> movement(Iterable<Actor> actors) {
        var speed = new WaveMetrics.ObservedSpeed();
        long posts = 0, laggingPosts = 0, membersEverLagging = 0, holds = 0, slowStops = 0, stuck = 0;
        for (var a : actors) {
            speed.include(a.traffic);
            posts += a.posts;
            laggingPosts += a.lagPosts;
            if (a.lagPosts > 0) membersEverLagging++;
            holds += a.holds;
            slowStops += a.stops;
            stuck += a.stuck;
        }
        var result = new LinkedHashMap<String, Object>();
        result.put("adjacentPostPairs", speed.samples);
        result.put("meanObservedSpeedBlocksPerTick", speed.mean());
        result.put("minObservedSpeedBlocksPerTick", speed.minimum());
        result.put("posts", posts);
        result.put("laggingPosts", posts == 0 ? null : laggingPosts);
        result.put("membersEverLagging", posts == 0 ? null : membersEverLagging);
        result.put("movementHoldEpisodes", holds);
        result.put("slowStopEpisodes", slowStops);
        result.put("stuckEpisodes", stuck);
        return result;
    }

    private static String countText(Iterable<Actor> src) {
        var counts = outcomes(src);
        return "arrived=" + counts.get(Outcome.ARRIVED) + " dead=" + counts.get(Outcome.DEAD) + " in-flight=" + counts.get(Outcome.IN_FLIGHT)
                + " lost=" + counts.get(Outcome.LOST) + " aborted=" + counts.get(Outcome.ABORTED) + " cleared-before-arrival=" + counts.get(Outcome.CLEARED);
    }

    private static Map<Outcome, Integer> outcomes(Iterable<Actor> src) {
        var result = new EnumMap<Outcome, Integer>(Outcome.class);
        for (var o : Outcome.values()) result.put(o, 0);
        for (var a : src) result.merge(a.outcome, 1, Integer::sum);
        return result;
    }

    /** Independent per-assignment evidence. March JOIN/landing/gate samples cannot reach this state. */
    static final class DeployMember {
        final long joinTick;
        final Vec3 from;
        Vec3 goal, focus, rejected, movedPose;
        int priority, drives, stalled, denials, flankTicks;
        String kind;
        long retry, assignment, movedTick = Long.MIN_VALUE, lastDenial = Long.MIN_VALUE;
        MarchNavigation.FlowStep permit;

        DeployMember(long tick, Vec3 from) { this.joinTick = retry = tick; this.from = from; }

        void select(Vec3 focus, int priority, String kind, long tick) {
            if (focus.equals(this.focus) && priority == this.priority && kind.equals(this.kind)) return;
            replace(tick);
            this.focus = focus;
            this.priority = priority;
            this.kind = kind;
        }

        void replace(long tick) {
            if (goal != null) rejected = goal;
            goal = movedPose = null;
            permit = null;
            assignment = 0;
            stalled = denials = 0;
            movedTick = lastDenial = Long.MIN_VALUE;
            retry = tick;
        }

        void refused(long tick) {
            if (lastDenial != tick - 1) denials = 0;
            lastDenial = tick;
            if (++denials >= RETRY) replace(tick + 1);
        }

        void observe(long tick, long postTick, Vec3 before, Vec3 now, MarchNavigation.FlowStep consumed,
                     boolean powered, boolean grounded) {
            boolean adjacent = postTick == tick - 1 && before != null;
            boolean ours = adjacent && consumed != null && consumed == permit && consumed.tick() == tick
                    && consumed.from().equals(before) && goal != null;
            permit = null;
            if (ours) drives++;
            if (ours && powered && grounded && Math.abs(now.y - before.y) <= LocalSweep.CONTACT_EPS
                    && before.distanceToSqr(now) <= 4 && before.distanceTo(goal) - now.distanceTo(goal) >= .020) {
                movedPose = now;
                movedTick = tick;
                stalled = 0;
            } else {
                // A short window outage can delay the live check, but evidence is only reusable at
                // that exact pose after uninterrupted real POSTs, never after an unapproved move.
                if (!adjacent || !grounded || !now.equals(movedPose)) {
                    movedPose = null;
                    movedTick = Long.MIN_VALUE;
                }
                stalled = ours && powered ? stalled + 1 : 0;
            }
        }

        MarchNavigation.FlowStep inward(SurfaceSweep.Access world, Vec3 pose, float width, float height, long tick) {
            Vec3 aim = SurfaceSweep.inward(world, width / 2.0, height, pose);
            if (aim == null) return null;
            // Deliberately not the assignment permit: recentering can never certify a seat.
            permit = null;
            movedPose = null;
            movedTick = Long.MIN_VALUE;
            return new MarchNavigation.FlowStep(pose, aim, width, height, .90, tick);
        }

        boolean confirmed(WaveDeploy deploy, Vec3 pose, long tick, WaveFlow.Sweep sweep) {
            return goal != null && movedTick >= joinTick && movedTick < tick && pose.equals(movedPose)
                    && deploy.at(pose, goal) && WaveDeploy.clear(pose, goal, sweep);
        }
    }

    static final class Actor {
        final Biter mob;
        final UUID id;
        final Group group;
        final long spawnTick;
        final int slot;
        Outcome outcome = Outcome.IN_FLIGHT;
        String reason = "NEW";
        long postTick = Long.MIN_VALUE, readySince = Long.MIN_VALUE, nextSearch, lastUsefulMotion;
        Long outcomeTick;
        int cursor, failures, motionTicks, slow, posts, collisionPosts, lagPosts, holds, stops, stuck, chunkCrossings;
        double progress, earnedProgress;
        boolean readyForMove;
        final WaveRecovery recovery = new WaveRecovery();
        final WaveFlow.State flow = new WaveFlow.State();
        final SwarmNavigator.Motion swarm = new SwarmNavigator.Motion();
        final SwarmRecovery.State correction=new SwarmRecovery.State();
        MarchNavigation.FlowStep flowPermit;
        DeployMember deployment;
        RaidController.Member raider;
        final SurfaceHandoff landing = new SurfaceHandoff();
        SurfaceJoin surfaceJoin;
        long surfaceLandingSince = WaveRecovery.NEVER;
        final WaveBreach<BlockState> breach = new WaveBreach<>();
        final WaveBypassJoin bypass = new WaveBypassJoin();
        WaveGroupBreach.Obstruction collectiveObstruction;
        WaveGroupBreach.Report collectiveReport;
        DeferredPath pendingPath;
        final WaveMetrics.ObservedSpeed traffic = new WaveMetrics.ObservedSpeed();
        Double speed;
        Float health;
        Vec3 lastPosition;
        Boolean collided;
        boolean lagging, removedByClear, clearInProgress;
        Order order;
        String nextRequestReason = "INITIAL_LEG";
        long nextRequestCause, arrivalCheckId, traceRefusals, progressTick;
        int progressRevision;
        String progressBasis;

        MarchAlgorithm.Member member() {
            return new MarchAlgorithm.Member(slot,mob.position(),mob.getDeltaMovement(),mob.getBbWidth(),mob.getBbHeight());
        }

        Actor(Biter mob, Group group, long tick) { this(mob, mob.getUUID(), group, tick); }

        Actor(Biter mob, UUID id, Group group, long tick) {
            this.mob = mob; this.id = id; this.group = group; spawnTick = lastUsefulMotion = tick;
            slot = group.members.size() + 1;
        }
        void progressObserved(long tick, String basis) { progressTick = tick; progressBasis = basis; progressRevision = group.revision; }
        long assignmentId() { return order == null ? 0 : order.assignment; }
        WaveMetrics.Scope scope() { return LocalPathTrace.member(group.number, group.id.id(), id); }

        Map<String, Object> summary() {
            var result = new LinkedHashMap<String, Object>();
            result.put("uuid", id.toString()); result.put("wave", group.number); result.put("spawnTick", spawnTick);
            if (mob!=null) {
                result.put("entityType",net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString());
                result.put("width",mob.getBbWidth()); result.put("height",mob.getBbHeight());
            }
            result.put("outcome", outcome.name()); result.put("reason", reason); result.put("outcomeTick", outcomeTick);
            result.put("posts", posts); result.put("lastPostTick", posts == 0 ? null : postTick);
            result.put("lastHealth", health); result.put("lastPosition", lastPosition == null ? null : List.of(lastPosition.x, lastPosition.y, lastPosition.z));
            result.put("observedDistanceBlocks", traffic.samples == 0 ? null : traffic.distance); result.put("adjacentPostPairs", traffic.samples);
            result.put("chunkCrossingsBetweenAdjacentPosts", traffic.samples == 0 ? null : chunkCrossings);
            result.put("lastObservedSpeedBlocksPerTick", speed);
            result.put("meanObservedSpeedBlocksPerTick", traffic.mean()); result.put("minObservedSpeedBlocksPerTick", traffic.minimum());
            result.put("lastCursor", cursor); result.put("lastProgressBlocks", posts == 0 ? null : progress);
            result.put("earnedProgressBlocks", posts == 0 ? null : earnedProgress);
            result.put("flow", Map.of("permits", flow.permits, "adjacentDrivenPosts", flow.driven,
                    "positiveLongitudinalBlocks", flow.forwardBlocks, "gatesPassed", flow.gates,
                    "optionalShoulderDenials", flow.shoulderDenials));
            result.put("horizontalCollisionPosts", posts == 0 ? null : collisionPosts); result.put("laggingPosts", posts == 0 ? null : lagPosts);
            result.put("movementHoldEpisodes", holds); result.put("slowStopEpisodes", stops); result.put("stuckEpisodes", stuck);
            result.put("removedByClear", removedByClear);
            if (deployment != null) {
                result.put("deployJoinTick", deployment.joinTick);
                result.put("deployFrom", LocalSweep.xyz(deployment.from));
                result.put("deployGoal", deployment.goal == null ? null : LocalSweep.xyz(deployment.goal));
                result.put("deployFocus", deployment.focus == null ? null : LocalSweep.xyz(deployment.focus));
                result.put("deployPriority", deployment.priority);
                result.put("deployKind", deployment.kind);
                result.put("deployDrives", deployment.drives);
            }
            return result;
        }
    }

    record DeferredPath(net.minecraft.world.level.pathfinder.Path path, int cursor, int targetCursor, int revision,
                        long request, long pathId, WaveRecovery.Attempt attempt, boolean afterOpening, boolean groupOpening,
                        WaveBypassJoin.Step bypass) {}

    static final class Order {
        final net.minecraft.world.level.pathfinder.Path path;
        final List<BlockPos> nodes;
        final int targetCursor;
        int cursor, revision, routePoints;
        long routeId;
        final double length;
        int epoch, lastIndex;
        boolean approach;
        long assignment;
        Order(net.minecraft.world.level.pathfinder.Path path, int cursor, int targetCursor, int revision, int epoch, long routeId, int routePoints) {
            this.path = path; this.cursor = cursor; this.targetCursor = targetCursor;
            this.revision = revision; this.epoch = epoch; lastIndex = path.getNextNodeIndex();
            this.routeId = routeId; this.routePoints = routePoints;
            var positions = new ArrayList<BlockPos>();
            double len = 0;
            for (int i = 0; i < path.getNodeCount(); i++) {
                var p = path.getNodePos(i); positions.add(p);
                if (i > 0) len += Math.sqrt(p.distSqr(positions.get(i - 1)));
            }
            nodes = List.copyOf(positions); length = len;
        }
        boolean sameNodes() {
            if (path.getNodeCount() != nodes.size()) return false;
            for (int i = 0; i < nodes.size(); i++) if (!nodes.get(i).equals(path.getNodePos(i))) return false;
            return true;
        }
    }

    static final class Group {
        final int number;
        Phase phase = Phase.MARCH;
        MarchAlgorithms.Driver driver, reported;
        JourneyRoute journey;
        WaveDeploy deploy;
        WaveSignals signals;
        Long deployTick;
        UUID deployLeader;
        int deployPositionCount, deployCombatCount, deployMachineCount, nextDeployMember;
        final long born;
        final March id;
        final List<Actor> members = new ArrayList<>();
        final WaveGroupBreach<BlockState> collective = new WaveGroupBreach<>();
        Actor leader, vacatedLeader;
        String skip, rebuild;
        GroupDecisionTrace.Pending request;
        Proof proof;
        final Set<Proof> testedProofs = new HashSet<>();
        boolean proofFresh, limitReported;
        int tailGrace;
        List<Cell> trail = Collections.emptyList();
        double[] lengthAt;
        double length, stretch, maxStretch;
        Long firstArrival, lastArrival;
        String routeStatus;
        int revision, rebuilds, frontier, leaderChanges;
        long nextRebuild, cooldownCause, routeEvent, routeExceptionEvent, routeVisits, mapNs, routeNs, localPrepareNs, validationNs, installNs;
        long requests, validations, reuses, issues, refusals, drops, tailSpreadTicks;
        long flowSweeps, flowSweepNs;
        final WaveCosts costs = new WaveCosts();
        final Map<String, Long> holdTicks = new HashMap<>(), reject = new HashMap<>();

        Group(int number, long born, March id) { this.number = number; this.born = born; this.id = id; }

        void beginDeploy(Actor initiator, Vec3 center, long tick, Function<Actor, Vec3> pose, Consumer<Actor> cancelMarch) {
            if (phase != Phase.MARCH) throw new IllegalStateException("duplicate deployment");
            Cell goal = trail.getLast(), previous = trail.get(trail.size() - 2);
            deploy = new WaveDeploy(center, Integer.compare(goal.x(), previous.x()), Integer.compare(goal.z(), previous.z()), members.size());
            deployTick = tick;
            deployLeader = initiator.id;
            phase = Phase.DEPLOY;
            for (Actor a : members) if (a.outcome == Outcome.IN_FLIGHT) {
                a.deployment = new DeployMember(tick, pose.apply(a));
                a.readyForMove = a.lagging = false;
                a.flowPermit = null;
                a.flow.commanded = null;
            }
            for (Actor a : members) if (a.outcome == Outcome.IN_FLIGHT) cancelMarch.accept(a);
        }

        WaveMetrics.Scope scope() { return LocalPathTrace.group(number, id.id()); }
        int count(Outcome outcome) { return (int) members.stream().filter(a -> a.outcome == outcome).count(); }
        int cleared() { return (int) members.stream().filter(a -> a.removedByClear || a.outcome == Outcome.CLEARED).count(); }

        Map<String, Object> summary() {
            var result = new LinkedHashMap<String, Object>();
            result.put("number", number); result.put("marchId", id.id().toString()); result.put("attemptTick", born); result.put("skippedReason", skip);
            result.put("outcomes", outcomes(members)); result.put("removedByClear", cleared());
            if (deployTick != null) {
                result.put("deployTick", deployTick);
                result.put("deployLeader", deployLeader.toString());
                result.put("deployPositionCount", deployPositionCount);
                result.put("deployCombatCount", deployCombatCount);
                result.put("deployMachineCount", deployMachineCount);
            }
            result.put("firstArrivalTick", firstArrival); result.put("lastArrivalTick", lastArrival);
            result.put("firstArrivalElapsedTicks", firstArrival == null ? null : firstArrival - born);
            result.put("lastArrivalElapsedTicks", lastArrival == null ? null : lastArrival - born);
            result.put("lastLeader", leader == null ? null : leader.id.toString()); result.put("leaderChanges", leaderChanges);
            result.put("maxProjectedStretchBlocks", revision == 0 ? null : maxStretch); result.put("stretchedTicks", tailSpreadTicks);
            result.put("lastRouteLengthBlocks", revision == 0 ? null : length); result.put("lastRouteWaypoints", trail.size());
            result.put("mapNs", mapNs); result.put("routeNs", routeNs); result.put("totalRouteNodesVisited", routeVisits);
            result.put("rebuildAttempts", rebuilds); result.put("routeRevision", revision);
            result.put("frontierCursor", frontier); result.put("tailGraceUsedTicks", tailGrace);
            if (driver!=null) result.put("lastMarchAlgorithm",driver.summary());
            var finderTiming = costs.get(Check.PATH_FINDER);
            result.put("nativeRequests", requests); result.put("pathFinderCalls", finderTiming.count); result.put("pathFinderNs", finderTiming.total);
            result.put("checkTimings", costs.summary()); result.put("movement", movement(members));
            result.put("nativePrepareNs", localPrepareNs); result.put("remainingAndNewPathInspections", validations); result.put("inspectionNs", validationNs);
            result.put("flowSweepCalls", flowSweeps); result.put("flowSweepNs", flowSweepNs);
            result.put("pathKeeps", reuses); result.put("pathIssues", issues); result.put("installNs", installNs); result.put("pathRefusals", refusals);
            result.put("pathDrops", drops); result.put("holdActorTicks", Map.copyOf(holdTicks)); result.put("refusalReasons", Map.copyOf(reject));
            return result;
        }
    }
}
