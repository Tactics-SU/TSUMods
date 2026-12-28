package su.tactics.tsubiters.waves;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import static su.tactics.tsubiters.waves.WaveMetrics.Kind.GROUP_BREACH;
import static su.tactics.tsubiters.waves.WaveMetrics.NOT_APPLICABLE;

/** Group-scope V3 decision and work; UUIDs remain explicit, with no synthetic actor or path assignment. */
final class GroupBreachTrace {
    private GroupBreachTrace() {}

    static long emit(WaveMetrics m, WaveMetrics.Scope scope, WaveGroupBreach<?> job, long tick, String event, String reason,
                     BlockPos block, int stage, UUID member, long assignment, Map<String, Object> extra) {
        if (!m.recordingEvents()) { m.countAtLimit(GROUP_BREACH); return 0; }
        var d = new LinkedHashMap<String, Object>(extra);
        var section = job.section;
        d.put("event", event); d.put("reason", reason); d.put("request_id", job.request);
        d.put("worker_uuid", job.worker); d.put("route_revision", section.revision()); d.put("route_cursor", section.cursor());
        d.put("wall_plane", section.plane()); d.put("block", block == null ? NOT_APPLICABLE : LocalSweep.xyz(block));
        if (stage >= 0) d.put("crack_stage", stage);
        if (member != null) d.put("member_uuid", member);
        if (assignment > 0) d.put("resumed_assignment_id", assignment);
        if (event.equals("STOP")) d.put("affected_uuids", job.affected);
        var waited = job.work.windowEvidence();
        if (!waited.isEmpty()) d.put("window_pause", waited);
        var parents = event.equals("DECISION") ? WaveGroupBreach.parents(job.reports, job.request) : LocalPathTrace.causes(job.cause, assignment);
        return job.cause = m.event(tick, scope, GROUP_BREACH, parents, d);
    }

    static long decision(WaveMetrics m, WaveMetrics.Scope scope, WaveGroupBreach<?> job, long tick,
                         WaveBreach.Decision outcome, WaveBreachLane.Frame frame, Vec3 position, long post) {
        if (!m.recordingEvents()) { m.countAtLimit(GROUP_BREACH); return 0; }
        var lane = job.work.lane;
        var reports = job.reports.stream().map(r -> Map.of("member_uuid", r.member(), "tick", r.tick(), "refusal_id", r.event(),
                "active_tick", r.obstruction().tick(), "active_refusal_id", r.obstruction().event(),
                "obstruction", LocalSweep.xyz(r.obstruction().block()), "goal", LocalSweep.xyz(r.goal()))).toList();
        return emit(m, scope, job, tick, "DECISION", outcome.reason(), outcome.block(), -1, null, 0, Map.ofEntries(
                Map.entry("reporting_uuids", job.reports.stream().map(WaveGroupBreach.Report::member).toList()), Map.entry("reports", reports),
                Map.entry("allowed", outcome.allowed()), Map.entry("position", LocalSweep.xyz(position)), Map.entry("post_tick", post),
                Map.entry("axis", lane.xAxis() ? "X" : "Z"), Map.entry("sign", lane.sign()),
                Map.entry("gap_blocks", Math.max(0, lane.gap(frame))), Map.entry("lane_blocks", lane.blocks().stream().map(LocalSweep::xyz).toList()),
                Map.entry("bypass", outcome.reason().equals("POSSIBLE_SHORT_BYPASS") ? "POSSIBLE" : "NO_SHORT_BYPASS")));
    }
}
