package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import su.tactics.tsubiters.NavigationConfig.GroupRoutePlanner;
import su.tactics.tsubiters.route.FlatGroupRoute.Cell;
import static su.tactics.tsubiters.waves.LocalPathTrace.causes;
import static su.tactics.tsubiters.waves.WaveMetrics.Kind;
import static su.tactics.tsubiters.waves.WaveMetrics.NOT_APPLICABLE;
import static su.tactics.tsubiters.waves.WaveMetrics.NOT_OBSERVED;
import static su.tactics.tsubiters.waves.WaveRun.Outcome.IN_FLIGHT;

/** Server-thread observer. No route/actor/world objects go in an event; only copied bounded values. */
final class GroupDecisionTrace {
    enum Status { DEFERRED, EXECUTED, REPLACED, CANCELED, LIMIT }
    record RouteWork(String result, int visited, long surveyNs, long searchNs, long commitNs,
                     long selectionId, Map<String, Object> alternatives) {
        boolean found() { return result.equals("FOUND"); }
    }
    static final class Pending {
        final long id, tick;
        final String reason;
        String delay, delayedWindow;
        Pending(long id, long tick, String reason) { this.id = id; this.tick = tick; this.reason = reason; }
    }

    static long trigger(WaveMetrics metrics, WaveRun.Group group, WaveRun.Actor a, long tick, String reason, long cause) {
        Kind kind = a == null ? Kind.GROUP_TRIGGER : Kind.MEMBER_TRIGGER;
        if (!metrics.recordingEvents()) { metrics.countAtLimit(kind); return 0; }
        var data = new LinkedHashMap<String, Object>();
        data.put("reason", reason);
        if (a != null) {
            data.put("slot", a.slot);
            data.put("route_cursor", a.cursor);
            data.put("trail_points", group.trail.size());
            if (reason.equals("STUCK")) {
                data.put("motion_ticks", a.motionTicks);
                data.put("last_useful_motion_tick", a.lastUsefulMotion);
                data.put("stuck_threshold_ticks", WaveRules.STUCK_TICKS);
            }
        }
        return metrics.event(tick, a == null ? group.scope() : a.scope(), kind, causes(cause), data);
    }

    static Pending request(WaveMetrics metrics, WaveRun.Group group, WaveRun.Actor a, long tick, String reason, long trigger) {
        if (!metrics.enabled()) return null;
        long id = 0;
        if (metrics.recordingEvents()) {
            var data = Map.of("reason", reason, "trigger_id", eventRef(trigger),
                    "initiator_uuid", a == null ? NOT_APPLICABLE : a.id,
                    "initiator_consecutive_refusals", a == null ? NOT_APPLICABLE : a.failures,
                    "group_before", snapshot(metrics, group, tick));
            id = metrics.event(tick, group.scope(), Kind.GROUP_REQUEST, causes(trigger), data);
        } else metrics.countAtLimit(Kind.GROUP_REQUEST);
        return new Pending(id, tick, reason);
    }

    static void delay(WaveMetrics metrics, WaveRun.Group group, long tick, String gate, String window) {
        var pending = group.request;
        if (pending == null || gate.equals(pending.delay) && window.equals(pending.delayedWindow)) return;
        pending.delay = gate;
        pending.delayedWindow = window;
        boolean cooldown = gate.equals("COOLDOWN");
        decision(metrics, group, pending, tick, Status.DEFERRED, gate, null, null, 0, cooldown ? group.cooldownCause : 0,
                "KEEP_PENDING", cooldown ? Map.of("window_state", window, "cooldown_cause_id", eventRef(group.cooldownCause))
                        : Map.of("window_state", window));
    }

    static long decision(WaveMetrics metrics, WaveRun.Group g, Pending p, long tick, Status status,
                         String reason, Map<String, Object> before, RouteWork work, long replacement,
                         long otherCause, String consequence, Map<String, Object> extra) {
        // A failed search is an execution of an attempt, not a terminal resolution of this pending request.
        Kind kind = status == null ? Kind.GROUP_ATTEMPT : Kind.GROUP_DECISION;
        if (!metrics.recordingEvents()) {
            // Even an unallocated terminal must remove its request from the producer's open set.
            if (kind == Kind.GROUP_DECISION && status != Status.DEFERRED && p != null && p.id > 0)
                return metrics.event(tick, g.scope(), kind, List.of(), Map.of("status", status.name(), "request_id", p.id));
            metrics.countAtLimit(kind);
            return 0;
        }
        if (p == null) return 0;
        var data = new LinkedHashMap<String, Object>(extra);
        long selection = work == null ? 0 : work.selectionId();
        if (selection > 0) data.put("route_selection_id", selection);
        data.put("request_id", p.id);
        if (status != null) data.put("status", status.name());
        data.put("reason", reason);
        data.put("requested_reason", p.reason);
        data.put("waited_ticks", tick - p.tick);
        data.put("group_before", before == null ? snapshot(metrics, g, tick) : before);
        data.put("attempts_after", g.rebuilds);
        data.put("next_eligible_tick_after", g.nextRebuild == 0 ? NOT_APPLICABLE : g.nextRebuild);
        data.put("search_ran", work != null);
        data.put("visited_nodes", work == null ? NOT_APPLICABLE : work.visited());
        data.put("survey_ns", work == null ? NOT_APPLICABLE : work.surveyNs());
        data.put("search_ns", work == null ? NOT_APPLICABLE : work.searchNs());
        data.put("route_commit_ns", work == null || !work.found() ? NOT_APPLICABLE : work.commitNs());
        data.put("new_trail", work == null || !work.found() ? NOT_APPLICABLE : trail(g));
        data.put("alternatives", work == null ? NOT_APPLICABLE : work.alternatives());
        data.put("consequence", consequence);
        if (status == Status.REPLACED) data.put("replacement_id", replacement);
        long routeError = status == Status.CANCELED ? g.routeExceptionEvent : 0;
        if (routeError > 0) data.put("route_exception_id", routeError);
        return metrics.event(tick, g.scope(), kind, causes(p.id, replacement, otherCause, routeError, selection), data);
    }

    static long selection(WaveMetrics metrics, WaveRun.Group g, long tick, long request, GroupRoutePlanner mode,
                          Cell source, BlockPos goal, boolean rebuild, String result, GroupRouteChoice.Choice choice,
                          long surveyNs, long searchNs) {
        var kind = Kind.GROUP_ROUTE_SELECTION;
        if (!metrics.recordingEvents()) { metrics.countAtLimit(kind); return 0; }
        long start = System.nanoTime();
        var fallback = choice.fallback();
        var data = Map.ofEntries(Map.entry("request_id", eventRef(request)), Map.entry("mode", mode.name()),
                Map.entry("stage", rebuild ? "REBUILD" : "INITIAL"), Map.entry("result", result),
                Map.entry("route_installed", result.equals("FOUND")), Map.entry("engine_used", choice.last().engine().name()),
                Map.entry("primary", choice.primary().evidence(goal.getY())),
                Map.entry("fallback", fallback == null ? NOT_APPLICABLE : fallback.evidence(goal.getY())),
                Map.entry("switch_reason", fallback == null ? NOT_APPLICABLE : choice.primary().reason()),
                Map.entry("visited_nodes", choice.visited()), Map.entry("visit_limit", WaveRules.MAP_BUDGET),
                Map.entry("survey_ns", surveyNs), Map.entry("search_ns", searchNs),
                Map.entry("source", List.of(source.x(), goal.getY(), source.z())), Map.entry("goal", LocalSweep.xyz(goal)));
        metrics.chargeTrace(System.nanoTime() - start);
        return metrics.event(tick, g.scope(), kind, causes(request), data);
    }

    static void effect(WaveMetrics metrics, WaveRun.Group g, long tick, long decision, String effect, long applyNs) {
        if (!metrics.recordingEvents()) { metrics.countAtLimit(Kind.GROUP_EFFECT); return; }
        metrics.event(tick, g.scope(), Kind.GROUP_EFFECT, causes(decision), Map.of("decision_id", eventRef(decision),
                "effect", effect, "group_after", snapshot(metrics, g, tick), "apply_ns", applyNs < 0 ? NOT_APPLICABLE : applyNs));
    }

    static long searchException(WaveMetrics metrics, WaveRun.Group g, long tick, long request, boolean searchRan,
                                long mapNs, long searchNs) {
        if (!metrics.recordingEvents()) { metrics.countAtLimit(Kind.GROUP_ATTEMPT); return 0; }
        return metrics.event(tick, g.scope(), Kind.GROUP_ATTEMPT, causes(request), Map.of(
                "request_id", request, "reason", "EXCEPTION", "search_ran", searchRan,
                "visited_nodes", searchRan ? NOT_OBSERVED : NOT_APPLICABLE, "survey_ns", mapNs,
                "search_ns", searchRan ? searchNs : NOT_APPLICABLE, "failure_stage", searchRan ? "SEARCH" : "SURVEY"));
    }

    static void backoff(WaveMetrics metrics, WaveRun.Group g, long tick) {
        if (!metrics.recordingEvents()) { metrics.countAtLimit(Kind.GROUP_EFFECT); return; }
        if (g.request != null) metrics.event(tick, g.scope(), Kind.GROUP_EFFECT, causes(g.request.id),
                Map.of("request_id", g.request.id, "effect", "PENDING_LEADER_HOLD", "leader_uuid", g.leader.id));
    }

    static Object eventRef(long id) { return id == 0 ? NOT_OBSERVED : id; }

    private static Object trail(WaveRun.Group g) {
        return g.revision == 0 ? NOT_APPLICABLE : Map.of("revision", g.revision, "event_id", eventRef(g.routeEvent),
                "waypoints", g.trail.size(), "length_blocks", g.length);
    }

    static Map<String, Object> snapshot(WaveMetrics metrics, WaveRun.Group g, long tick) {
        long start = System.nanoTime();
        var members = new ArrayList<Map<String, Object>>();
        var live = new ArrayList<java.util.UUID>();
        long refusals = 0;
        int distinct = 0, projected = 0;
        WaveRun.Actor tail = null;
        for (var a : g.members) {
            if (a.traceRefusals > 0) { distinct++; refusals += a.traceRefusals; }
            var p = projection(g, a);
            if (a.outcome == IN_FLIGHT) {
                live.add(a.id);
                if (p != NOT_OBSERVED) {
                    projected++;
                    if (tail == null || a.progress < tail.progress) tail = a;
                }
            }
            members.add(Map.of("uuid", a.id, "slot", a.slot, "outcome", a.outcome,
                    "cursor", a.cursor, "progress", p, "refusals_in_revision", a.traceRefusals,
                    "consecutive_refusals", a.failures, "controller_assignment_id",
                    a.order == null ? NOT_APPLICABLE : eventRef(a.assignmentId())));
        }
        var result = Map.ofEntries(Map.entry("trail", trail(g)), Map.entry("frontier_cursor", g.frontier),
                Map.entry("leader_uuid", g.leader == null ? NOT_APPLICABLE : g.leader.id),
                Map.entry("head_progress", g.leader == null || g.leader.outcome != IN_FLIGHT ? NOT_APPLICABLE : projection(g, g.leader)),
                Map.entry("tail_uuid", live.isEmpty() ? NOT_APPLICABLE : tail == null || projected != live.size() ? NOT_OBSERVED : tail.id),
                Map.entry("tail_progress", live.isEmpty() ? NOT_APPLICABLE : tail == null || projected != live.size() ? NOT_OBSERVED : projection(g, tail)),
                Map.entry("members_with_progress", projected), Map.entry("group_size", g.members.size()),
                Map.entry("in_flight_uuids", List.copyOf(live)), Map.entry("members", List.copyOf(members)),
                Map.entry("refusals_in_revision", refusals), Map.entry("distinct_refusing_members", distinct),
                Map.entry("repeat_refusals_in_revision", refusals - distinct), Map.entry("attempts_before", g.rebuilds),
                Map.entry("attempt_limit", WaveRules.MAX_REBUILDS), Map.entry("cooldown_ticks", WaveRules.REBUILD_COOLDOWN),
                Map.entry("next_eligible_tick", g.nextRebuild == 0 ? NOT_APPLICABLE : g.nextRebuild),
                Map.entry("cooldown_remaining_ticks", Math.max(0, g.nextRebuild - tick)));
        metrics.chargeTrace(System.nanoTime() - start);
        return result;
    }

    private static Object projection(WaveRun.Group g, WaveRun.Actor a) {
        if (a.progressBasis == null || a.progressRevision != g.revision) return NOT_OBSERVED;
        return Map.of("blocks", a.progress, "tick", a.progressTick, "basis", a.progressBasis);
    }
}
