package su.tactics.tsubiters.waves;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import static su.tactics.tsubiters.waves.WaveMetrics.Kind.MEMBER_BREACH;
import static su.tactics.tsubiters.waves.WaveMetrics.NOT_APPLICABLE;

/** Single bounded v3 witness for individual work, not a proof of physical crossing. */
record WaveBreachTrace(WaveMetrics metrics, WaveMetrics.Scope scope, int slot, Vec3 position, long postTick) {
    void decision(WaveBreach<?> b, long tick, WaveBreach.Decision outcome, int chance, WaveBreachLane.Frame frame) {
        if (!metrics.recordingEvents()) { metrics.countAtLimit(MEMBER_BREACH); return; }
        var failures = b.failures.stream().map(f -> Map.of("tick", f.tick(), "refusal_id", GroupDecisionTrace.eventRef(f.eventId()),
                "goal", LocalSweep.xyz(f.goal()))).toList();
        emit(b, tick, "DECISION", outcome.reason(), outcome.block(), -1, 0, Map.ofEntries(
                Map.entry("failures", failures.size()), Map.entry("failed_attempts", failures), Map.entry("no_progress_ticks", b.quiet(tick)),
                Map.entry("allowed", outcome.allowed()), Map.entry("chance_percent", chance),
                Map.entry("roll", outcome.roll() < 0 ? NOT_APPLICABLE : outcome.roll()),
                Map.entry("gap_blocks", Math.max(0, b.lane.gap(frame))), Map.entry("wall_plane", b.lane.plane()),
                Map.entry("axis", b.lane.xAxis() ? "X" : "Z"), Map.entry("sign", b.lane.sign()),
                Map.entry("bypass", outcome.reason().equals("POSSIBLE_SHORT_BYPASS") ? "POSSIBLE" : "NO_SHORT_BYPASS"),
                Map.entry("lane_blocks", b.lane.blocks().stream().map(LocalSweep::xyz).toList())));
    }

    void emit(WaveBreach<?> b, long tick, String event, String reason, BlockPos p, int stage, long assignment, Map<String, Object> extra) {
        if (!metrics.recordingEvents()) { metrics.countAtLimit(MEMBER_BREACH); return; }
        long start = System.nanoTime();
        var data = new LinkedHashMap<String, Object>(extra);
        data.put("event", event); data.put("reason", reason); data.put("episode", b.episode);
        data.put("route_revision", b.revision); data.put("route_cursor", b.cursor);
        data.put("slot", slot); data.put("position", LocalSweep.xyz(position)); data.put("post_tick", postTick);
        data.put("block", p == null ? NOT_APPLICABLE : LocalSweep.xyz(p));
        if (stage >= 0) data.put("crack_stage", stage);
        if (assignment > 0) data.put("resumed_assignment_id", assignment);
        var window = b.windowEvidence();
        if (!window.isEmpty()) data.put("window_pause", window);
        if (event.equals("DECISION")) {
            var paused = b.preDecisionPauseEvidence();
            if (!paused.isEmpty()) {
                data.put("pre_decision_pause", paused);
                data.put("ready_no_progress_ticks", b.readyQuiet(tick));
            }
        }
        List<Long> parents = event.equals("DECISION") ? b.failures.stream().map(WaveBreach.Failed::eventId)
                .filter(id -> id > 0).distinct().toList() : LocalPathTrace.causes(b.cause, assignment);
        metrics.chargeTrace(System.nanoTime() - start);
        b.cause = metrics.event(tick, scope, MEMBER_BREACH, parents, data);
    }
}
