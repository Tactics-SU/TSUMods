package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.NavigationConfig.WaveBreachSettings;
import su.tactics.tsubiters.breach.BreachPolicy;
import su.tactics.tsubiters.waves.WaveBreachLane.Cell;
import su.tactics.tsubiters.waves.WaveBreachLane.Frame;
import su.tactics.tsubiters.waves.WaveBreachLane.Lane;

/** Individual work only; independent of the N2 recovery budget and never a movement owner. */
final class WaveBreach<S> {
    static final int SWING_TICKS = 6, DEADLINE = 420, PROBE_LIMIT = 2, WINDOW_PAUSE_LIMIT = 12;
    static final int PRE_DECISION_PAUSE_LIMIT = 12;
    private static final double POSE_EPS_SQR = 1e-8, PROGRESS_EPS = 1e-6;
    private static final int FAILURE_LIMIT = WaveRecovery.LOCAL_TRIES + PROBE_LIMIT;
    private static final long NEVER = Long.MIN_VALUE;

    interface Access<S> extends WaveBreachLane.View {
        Frame frame();
        S state(BlockPos p);
        String permission();
        boolean material(BlockPos p, S expected);
        float hardness(BlockPos p, S expected);
        boolean contact(BlockPos p);
        boolean canDestroy(BlockPos p, S expected);
        boolean hook(BlockPos p, S expected);
        boolean remove(BlockPos p);
        void strike(BlockPos p, int stage);
        void clear(BlockPos p);
    }

    @FunctionalInterface interface Signal { void event(String kind, String reason, BlockPos block, int stage); }
    record Decision(String reason, boolean allowed, BlockPos block, int roll) {}
    record Failed(long tick, long eventId, BlockPos goal) {}
    record Footing<S>(Lane lane, BlockPos goal, Map<BlockPos, S> occupied) {}

    int revision, cursor, episode;
    long last = NEVER, first = NEVER, began, nextHit;
    private double best, unlock = Double.POSITIVE_INFINITY;
    private boolean decided;
    private Footing<S> evidence;
    private Vec3 previousPost, pausedPost;
    private double previousProgress, pausedProgress;
    private boolean prePaused;
    private int prePauseTicks;
    private long prePauseFirst, prePauseLast;
    private final Map<String, Integer> prePauseByState = new LinkedHashMap<>();
    private final List<Long> prePausedTicks = new ArrayList<>(PRE_DECISION_PAUSE_LIMIT);
    final List<Failed> failures = new ArrayList<>(FAILURE_LIMIT);
    private final java.util.Set<BlockPos> probes = new java.util.HashSet<>();
    private final Map<BlockPos, S> remaining = new LinkedHashMap<>(), open = new LinkedHashMap<>();
    private final Map<String, Integer> windowPauseByState = new LinkedHashMap<>();
    private int windowPauseTicks, windowResumes;
    private long firstWindowPause, lastWindowPause = NEVER, lastWindowResume;
    private boolean windowPaused;
    private BlockPos goal;
    Lane lane;
    boolean working, retry, retryIssued;
    long cause;
    BlockPos target;
    private BreachPolicy.Work progress;

    void observe(int revision, int cursor, long tick, double progress) { observe(revision, cursor, tick, progress, null); }

    void observe(int revision, int cursor, long tick, double progress, Vec3 post) {
        if (prePaused) pause(); // the caller must explicitly revalidate the wall before ordinary ready observation
        if (this.revision != revision || this.cursor != cursor) {
            pause(); best = progress;
            probes.clear();
            this.revision = revision; this.cursor = cursor;
            // A rebase alone is not progress; never grant a new roll from changed coordinates.
            if (decided) unlock = progress + 1.5;
        } else if (last == NEVER || progress >= best + .04) {
            pause(); best = progress;
        } else if (tick != last + 1) pause();
        if (progress >= unlock && !working && !retry && !retryIssued) {
            decided = false; unlock = Double.POSITIVE_INFINITY; probes.clear();
        }
        last = tick; previousPost = post; previousProgress = progress;
    }

    void pause() {
        last = first = NEVER; failures.clear(); evidence = null;
        clearPrePause(); previousPost = null;
    }

    private void clearPrePause() {
        prePaused = false; prePauseTicks = 0; pausedPost = null; prePauseByState.clear(); prePausedTicks.clear();
    }

    static boolean samePausePose(Vec3 a, Vec3 b) { return a != null && b != null && a.distanceToSqr(b) <= POSE_EPS_SQR; }

    /** Only continue an already witnessed refusal sequence; WAIT never has a world adapter or counts an attempt. */
    boolean pauseBeforeDecision(long now, String state, Frame frame, Vec3 post, double progress) {
        if (!tracking() || !transientWindow(state) || last != now - 1 || previousPost == null || frame == null
                || prePauseTicks >= PRE_DECISION_PAUSE_LIMIT || !evidence.goal().equals(frame.goal())
                || !evidence.lane().equals(WaveBreachLane.candidate(frame))) { pause(); return false; }
        if (!prePaused) { pausedPost = previousPost; pausedProgress = previousProgress; }
        if (!samePausePose(pausedPost, post) || Math.abs(pausedProgress - progress) > PROGRESS_EPS) { pause(); return false; }
        prePaused = true;
        if (prePauseTicks++ == 0) prePauseFirst = now;
        prePauseLast = last = now;
        prePauseByState.merge(state, 1, Integer::sum); prePausedTicks.add(now);
        return true;
    }

    boolean awaitingRecheck() { return prePaused; }

    void recheckBeforeDecision(long now, Vec3 post, double progress, Access<S> w) {
        if (!prePaused) return;
        if (last != now - 1 || !samePausePose(pausedPost, post) || Math.abs(pausedProgress - progress) > PROGRESS_EPS
                || w == null || !evidence.equals(footing(w))) { pause(); return; }
        prePaused = false;
    }

    Map<String, Object> preDecisionPauseEvidence() {
        return prePauseTicks == 0 ? Map.of() : Map.of("ticks", prePauseTicks, "by_state", Map.copyOf(prePauseByState),
                "first_tick", prePauseFirst, "last_tick", prePauseLast, "paused_ticks", List.copyOf(prePausedTicks));
    }

    // Called only for a terminal local refusal. The live lane has to match on every counted failure.
    void failed(long tick, long eventId, BlockPos goal, Access<S> w) {
        if (decided || last != tick || working || prePaused) return;
        var snapshot = footing(w);
        if (snapshot == null) { first = NEVER; failures.clear(); evidence = null; clearPrePause(); return; }
        if (!snapshot.equals(evidence)) { first = tick; failures.clear(); evidence = snapshot; clearPrePause(); }
        if (failures.size() < FAILURE_LIMIT && (failures.isEmpty() || failures.getLast().tick() < tick)
                && failures.stream().noneMatch(f -> f.goal().equals(goal))) failures.add(new Failed(tick, eventId, goal));
    }

    boolean tracking() { return !decided && evidence != null && !failures.isEmpty(); }

    BlockPos probe(Access<S> w, WaveBreachSettings cfg, java.util.function.Predicate<BlockPos> ready) {
        if (!tracking() || prePaused || failures.size() >= cfg.failedAttempts() || probes.size() >= PROBE_LIMIT) return null;
        var now = footing(w);
        if (!evidence.equals(now)) { pause(); return null; }
        for (var point : WaveBreachLane.diagnosticGoals(now.lane(), w.frame())) {
            if (!probes.contains(point) && ready.test(point) && failures.stream().noneMatch(f -> f.goal().equals(point))) {
                probes.add(point);
                return point;
            }
        }
        return null;
    }

    int quiet(long tick) { return first == NEVER ? 0 : (int) Math.min(Integer.MAX_VALUE, tick - first); }
    int readyQuiet(long tick) { return quiet(tick) - prePauseTicks; }
    boolean eligible(WaveBreachSettings cfg, long tick) {
        return !decided && !prePaused && last == tick && failures.size() >= cfg.failedAttempts() && readyQuiet(tick) >= cfg.noProgressTicks();
    }

    Decision decide(WaveBreachSettings cfg, long tick, double earned, Access<S> w, IntSupplier random) {
        if (!eligible(cfg, tick)) return null;
        var snapshot = footing(w);
        if (snapshot == null || !snapshot.equals(evidence)) { pause(); return null; }
        decided = true;
        unlock = earned + 1.5;
        return begin(tick, w, snapshot, cfg.chancePercent(), random);
    }

    /** N5 already owns a corroborated shared request; only reuse the same passage and safety transaction. */
    Decision decideGroup(long tick, Access<S> w, Footing<S> expected) {
        if (decided) return null;
        var snapshot = footing(w);
        if (snapshot == null || !snapshot.equals(expected)) return null;
        decided = true;
        return begin(tick, w, snapshot, 0, null);
    }

    private Decision begin(long tick, Access<S> w, Footing<S> snapshot, int chance, IntSupplier random) {
        episode++;
        windowPauseByState.clear(); windowPauseTicks = windowResumes = 0;
        lastWindowPause = NEVER; windowPaused = false;
        lane = snapshot.lane();
        BlockPos firstBlock = lane.blocks().stream().filter(snapshot.occupied()::containsKey).filter(w::contact).findFirst().orElseThrow();
        if (WaveBreachLane.maybeCheapBypass(w, w.frame())) return new Decision("POSSIBLE_SHORT_BYPASS", false, firstBlock, -1);
        for (var entry : snapshot.occupied().entrySet()) if (!w.material(entry.getKey(), entry.getValue()))
            return new Decision("MATERIAL_OR_NEIGHBOR_DENIED", false, firstBlock, -1);
        String permission = w.permission();
        if (permission != null) return new Decision(permission, false, firstBlock, -1);
        for (var entry : snapshot.occupied().entrySet()) if (!w.canDestroy(entry.getKey(), entry.getValue()))
            return new Decision("CANNOT_ENTITY_DESTROY", false, firstBlock, -1);
        // Preflight may itself run a rule hook; never authorize work on a changed snapshot.
        permission = w.permission();
        if (permission != null) return new Decision(permission, false, firstBlock, -1);
        if (!snapshot.equals(footing(w))) return new Decision("BLOCK_OR_CONTACT_CHANGED", false, firstBlock, -1);
        int roll = random == null ? -1 : random.getAsInt();
        if (random != null && roll >= chance) return new Decision("CHANCE_REFUSED", false, firstBlock, roll);
        // Record even the already empty parts: a paused episode may not inherit a changed opening.
        for (var p : lane.blocks()) {
            var state = snapshot.occupied().get(p);
            if (state != null) remaining.put(p, state);
            else open.put(p, w.state(p));
        }
        goal = w.frame().goal().immutable();
        began = nextHit = tick;
        working = true;
        return new Decision("WORK_ALLOWED", true, firstBlock, roll);
    }

    static <S> Footing<S> footing(Access<S> w) {
        var f = w.frame();
        var lane = WaveBreachLane.candidate(f);
        if (lane == null) return null;
        var scan = WaveBreachLane.scan(w, lane, f);
        if (!scan.valid() || scan.remaining().isEmpty() || scan.remaining().stream().noneMatch(w::contact)) return null;
        var cells = new LinkedHashMap<BlockPos, S>();
        for (var p : scan.remaining()) {
            S state = w.state(p);
            if (state == null) return null;
            cells.put(p, state);
        }
        return new Footing<>(lane, f.goal(), Map.copyOf(cells));
    }

    /** This path has no Access and cannot read/edit a lane, swing or authorize motion. Null means keep holding. */
    String pauseWindow(long now, String state, Frame frame) {
        if (!working || !transientWindow(state)) return "WINDOW_NOT_TRANSIENT";
        if (now - began >= DEADLINE) return "WORK_TIMEOUT";
        if (!goal.equals(frame.goal())) return "ORDER_OR_MEMBER_CHANGED";
        if (!lane.equals(WaveBreachLane.candidate(frame))) return "CONTACT_LOST";
        if (lastWindowPause == now) return null;
        if (windowPauseTicks >= WINDOW_PAUSE_LIMIT) return "WINDOW_PAUSE_LIMIT";
        windowPaused = true;
        if (windowPauseTicks++ == 0) firstWindowPause = now;
        lastWindowPause = now;
        windowPauseByState.merge(state, 1, Integer::sum);
        return null;
    }

    static boolean transientWindow(String state) { return "CERTIFICATE_WAIT".equals(state) || "READINESS_WAIT".equals(state); }

    Map<String, Object> windowEvidence() {
        if (windowPauseTicks == 0) return Map.of();
        return Map.of("ticks", windowPauseTicks, "by_state", Map.copyOf(windowPauseByState), "first_tick", firstWindowPause,
                "last_tick", lastWindowPause, "resumes", windowResumes,
                "last_resume_tick", windowResumes == 0 ? WaveMetrics.NOT_APPLICABLE : lastWindowResume);
    }

    void step(long now, Access<S> w, Signal signal) {
        if (!working) return;
        if (now - began >= DEADLINE) { stop("WORK_TIMEOUT", w, signal); return; }
        String why = guard(w);
        if (why != null) { stop(why, w, signal); return; }
        if (windowPaused) {
            if (target == null ? remaining.keySet().stream().noneMatch(w::contact) : !w.contact(target)) {
                stop("CONTACT_LOST", w, signal); return;
            }
            if (WaveBreachLane.maybeCheapBypass(w, w.frame(), lane)) { stop("POSSIBLE_SHORT_BYPASS", w, signal); return; }
            windowPaused = false;
            windowResumes++; lastWindowResume = now;
        }
        if (now < nextHit) return;
        if (target == null) {
            target = remaining.keySet().stream().filter(w::contact).findFirst().orElse(null);
            if (target == null) { stop("CONTACT_LOST", w, signal); return; }
            progress = new BreachPolicy.Work(now, w.hardness(target, remaining.get(target)));
        }
        var p = target;
        var state = remaining.get(p);
        if (!w.contact(p)) { stop("CONTACT_LOST", w, signal); return; }
        if (!w.canDestroy(p, state)) { stop("CANNOT_ENTITY_DESTROY", w, signal); return; }
        // canEntityDestroy and visual callbacks are not trusted as world snapshots either.
        why = guard(w);
        if (why != null) { stop(why, w, signal); return; }
        nextHit = now + SWING_TICKS;
        boolean ready = progress.strike(now);
        int stage = progress.stage();
        w.strike(p, stage);
        signal.event("HIT", "WORKING", p, stage);
        if (!ready) return;
        why = beforeFinal(w, p, state);
        if (why != null) { stop(why, w, signal); return; }
        if (!w.hook(p, state)) { stop("NEOFORGE_VETO", w, signal); return; }
        why = beforeFinal(w, p, state);
        if (why == null) why = guard(w); // final reread after canEntityDestroy
        if (why == null && !w.contact(p)) why = "CONTACT_LOST";
        if (why != null) { stop(why, w, signal); return; }
        if (!w.remove(p) || w.cell(p) != Cell.AIR) { stop("DESTROY_NOT_OPEN", w, signal); return; }
        open.put(p, w.state(p));
        remaining.remove(p);
        w.clear(p);
        target = null; progress = null;
        signal.event("BLOCK_REMOVED", "DESTROYED", p, -1);
        if (remaining.isEmpty()) {
            var scan = WaveBreachLane.scan(w, lane, w.frame());
            stop(scan.valid() && scan.remaining().isEmpty() ? "PASSAGE_OPEN" : "PASSAGE_NOT_CONFIRMED", w, signal);
        }
    }

    private String beforeFinal(Access<S> w, BlockPos p, S state) {
        String why = guard(w);
        if (why != null) return why;
        if (!w.contact(p)) return "CONTACT_LOST";
        if (WaveBreachLane.maybeCheapBypass(w, w.frame(), lane)) return "POSSIBLE_SHORT_BYPASS";
        return w.canDestroy(p, state) ? null : "CANNOT_ENTITY_DESTROY";
    }

    private String guard(Access<S> w) {
        if (!working) return "ORDER_OR_MEMBER_CHANGED";
        String permission = w.permission();
        if (permission != null) return permission;
        var f = w.frame();
        if (!goal.equals(f.goal())) return "ORDER_OR_MEMBER_CHANGED";
        if (!WaveBreachLane.contact(lane, f) || windowPaused && !lane.equals(WaveBreachLane.candidate(f))) return "CONTACT_LOST";
        var scan = WaveBreachLane.scan(w, lane, f);
        if (!scan.valid()) return "LANE_UNSAFE_OR_UNREADY";
        if (scan.remaining().isEmpty() && windowPauseTicks == 0) return "EXTERNAL_OPEN";
        if (!remaining.keySet().equals(new java.util.HashSet<>(scan.remaining()))) return "BLOCK_CHANGED";
        for (var entry : open.entrySet()) if (w.state(entry.getKey()) != entry.getValue()) return "BLOCK_CHANGED";
        for (var entry : remaining.entrySet()) {
            if (w.state(entry.getKey()) != entry.getValue()) return "BLOCK_CHANGED";
            if (!w.material(entry.getKey(), entry.getValue())) return "MATERIAL_OR_NEIGHBOR_DENIED";
        }
        return null;
    }

    void stop(String why, Access<S> w, Signal signal) {
        if (!working) return;
        if (target != null) w.clear(target);
        finish(why, signal);
    }

    void finish(String why, Signal signal) {
        if (!working) return;
        var block = target;
        working = false; windowPaused = false; target = null; progress = null; remaining.clear(); open.clear();
        retry = "PASSAGE_OPEN".equals(why) || "EXTERNAL_OPEN".equals(why);
        signal.event("STOP", why, block, -1);
    }
}
