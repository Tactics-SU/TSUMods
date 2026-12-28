package su.tactics.tsubiters.waves;

import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import static su.tactics.tsubiters.waves.SwarmMap.*;
import static su.tactics.tsubiters.waves.WaveRun.Outcome.*;

/** Read-only adapter for the server-thread wave controller. No chunk or path queries. */
final class SwarmMapAccess {
    private final SwarmMapSnapshot history = new SwarmMapSnapshot();

    void post(WaveRun run, Mode mode, long tick) { sample(run, mode, tick, false); }

    Frame snapshot(WaveRun run, Mode mode, long tick) { return sample(run, mode, tick, true); }

    private Frame sample(WaveRun run, Mode mode, long tick, boolean export) {
        if (mode == Mode.OFF || run == null || !run.active()
                || run.level.getServer().getLevel(run.level.dimension()) != run.level) {
            history.scope(Mode.OFF, null, "");
            return SwarmMapSnapshot.EMPTY;
        }
        if (mode == Mode.RELEASE && !export) {
            history.scope(mode, null, "");
            return SwarmMapSnapshot.EMPTY;
        }
        String dimension = run.window.dimension;
        // A non-OP's RELEASE read may be interleaved with OPs' DEBUG reads of this same producer.
        if (mode == Mode.RELEASE) {
            var centers = new ArrayList<Point>();
            for (var group : run.groups) {
                int count = 0;
                double x = 0, z = 0;
                for (var actor : group.members) if (eligible(actor, run.level)) {
                    var position = actor.mob.position();
                    x += position.x;
                    z += position.z;
                    count++;
                }
                if (count != 0) centers.add(new Point(x / count, z / count));
            }
            return SwarmMapSnapshot.release(dimension, centers);
        }
        history.scope(mode, run, dimension);
        var dots = export ? new ArrayList<Dot>() : null;
        for (var group : run.groups) {
            var members = new ArrayList<Member>();
            double x = 0, z = 0;
            int dead = 0, lost = 0;
            boolean complete = true, marching = false, recovering = false, breaching = false;
            BlockPos breach = null;
            for (var actor : group.members) {
                if (actor.outcome == DEAD) dead++;
                else if (actor.outcome == LOST) lost++;
                if (!eligible(actor, run.level)) continue;
                var position = actor.mob.position();
                x += position.x;
                z += position.z;
                members.add(new Member(actor.slot, new Point(position.x, position.z), actor == group.leader, actor.lagging));
                complete &= actor.postTick == tick && actor.lastPosition != null
                        && actor.lastPosition.x == position.x && actor.lastPosition.z == position.z;
                if (!export) continue;
                if (group.collective.work.working && actor.id.equals(group.collective.worker)) {
                    breaching = true;
                    breach = group.collective.work.target;
                } else if (actor.breach.working) {
                    breaching = true;
                    breach = actor.breach.target;
                }
                marching |= actor.order != null && !actor.mob.wavePaused();
                recovering |= actor.recovery.active();
            }
            if (members.isEmpty()) {
                history.remove(group.number);
                continue;
            }
            var center = new Point(x / members.size(), z / members.size());
            history.observe(group.number, tick, members, center, complete);
            if (export) {
                var motion = history.motion(group.number);
                String state = breaching ? "Пролом" : group.rebuild != null ? "Перестроение"
                        : recovering ? "Восстановление" : marching ? "Поход" : "Ожидание";
                var point = breach == null ? null : new Point(breach.getX() + .5, breach.getZ() + .5);
                dots.add(new Dot(center, new Debug(group.number, members, dead, lost, state, motion.direction(), motion.trail(), point)));
            }
        }
        return export ? new Frame(dimension, dots) : SwarmMapSnapshot.EMPTY;
    }

    private static boolean eligible(WaveRun.Actor actor, ServerLevel level) {
        return actor.outcome == IN_FLIGHT && actor.mob.level() == level && actor.mob.isAlive() && actor.mob.waveMarching();
    }
}
