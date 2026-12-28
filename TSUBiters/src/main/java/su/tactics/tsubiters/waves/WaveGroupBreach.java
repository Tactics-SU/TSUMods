package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** One corroborated intervention per physical group, not a vote on the leader or a roll per member. */
final class WaveGroupBreach<S> {
    static final int EVIDENCE_TICKS = 64, RESUME_TICKS = 180, MAX_REVIEWS_PER_TICK = 2;

    record Section(int revision, int cursor, boolean xAxis, int sign, int plane, int y) {
        boolean matches(WaveBreachLane.Lane lane) {
            return xAxis == lane.xAxis() && sign == lane.sign() && plane == lane.plane() && y == lane.y();
        }
        boolean before(double minX, double maxX, double minZ, double maxZ) {
            return sign > 0 ? (xAxis ? maxX : maxZ) <= plane + LocalSweep.CONTACT_EPS
                    : (xAxis ? minX : minZ) >= plane + 1 - LocalSweep.CONTACT_EPS;
        }
        boolean after(double minX, double maxX, double minZ, double maxZ) {
            return sign > 0 ? (xAxis ? minX : minZ) >= plane + 1 - LocalSweep.CONTACT_EPS
                    : (xAxis ? maxX : maxZ) <= plane + LocalSweep.CONTACT_EPS;
        }
        boolean beyond(BlockPos goal) { return ((xAxis ? goal.getX() : goal.getZ()) - plane) * sign >= 1 && goal.getY() == y; }
    }

    static boolean individualAllowed(boolean groupEnabled, boolean groupOwned, boolean isolatedTail) {
        return !groupEnabled || !groupOwned && isolatedTail;
    }

    record Obstruction(Section section, BlockPos block, BlockState state, long tick, long event) {}
    record Report(UUID member, Obstruction obstruction, BlockPos goal, long tick, long event) {
        boolean current(long now, int revision, long post) {
            return post == now - 1 && section().revision() == revision && obstruction.tick() < tick && tick <= now
                    && now - obstruction.tick() <= EVIDENCE_TICKS && section().beyond(goal);
        }
        Section section() { return obstruction.section(); }
    }

    // First match by exact revision/leg/axis/plane; one report per distinct actor, even if it retried several times.
    static Map<Section, List<Report>> quorum(List<Report> current) {
        var buckets = new LinkedHashMap<Section, Map<UUID, Report>>();
        for (var v : current) buckets.computeIfAbsent(v.section(), k -> new LinkedHashMap<>()).putIfAbsent(v.member(), v);
        var result = new LinkedHashMap<Section, List<Report>>();
        for (var entry : buckets.entrySet()) if (entry.getValue().size() >= 2)
            result.put(entry.getKey(), List.copyOf(entry.getValue().values()));
        return result;
    }

    final WaveBreach<S> work = new WaveBreach<>();
    final Set<UUID> pending = new LinkedHashSet<>(), issued = new LinkedHashSet<>();
    boolean decided;
    Section section;
    BlockPos workGoal;
    UUID worker;
    long request, cause, openCause, resumeUntil;
    List<Report> reports = List.of();
    List<UUID> affected = List.of();

    void open(long now, List<UUID> affected) {
        this.affected = List.copyOf(affected);
        pending.addAll(affected);
        resumeUntil = now + RESUME_TICKS;
        openCause = cause;
    }

    boolean retrying(long now, int revision) { return !pending.isEmpty() && now <= resumeUntil && section.revision() == revision; }
    boolean canIssue(UUID who, long now, int revision) { return retrying(now, revision) && pending.contains(who) && !issued.contains(who); }
    void issue(UUID who) { issued.add(who); }
    void finishMember(UUID who) { pending.remove(who); }

    static List<Long> parents(List<Report> reports, long request) {
        var result = new ArrayList<Long>();
        if (request > 0) result.add(request);
        for (var r : reports) {
            if (r.obstruction().event() > 0) result.add(r.obstruction().event());
            if (r.event() > 0) result.add(r.event());
        }
        return result.stream().distinct().toList();
    }
}
