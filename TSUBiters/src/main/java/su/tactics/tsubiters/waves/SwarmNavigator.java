package su.tactics.tsubiters.waves;

import java.util.LinkedHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.api.MarchAlgorithm;

/** Group-owned, disposable field plans. A live sweep always has the last word. */
final class SwarmNavigator {
    private record Key(int cursor,float width,float height) {}
    private record Stored(long tick,SwarmField field) {}
    record Aim(SwarmCorridor section,Vec3 wanted,BlockPos exit) {}
    static final Aim WAIT=new Aim(null,null,null);
    private final LinkedHashMap<Key,Stored> fields=new LinkedHashMap<>(16,.75f,true);
    private final MarchAlgorithm.Corridor algorithm;
    private long built=Long.MIN_VALUE;
    private int revision=-1;
    long builds,waits;
    private long buildNs,firstNs,maxNs,maxTick,hits,evictions,limited;
    private int peakFields,peakVisits;
    java.util.Map<String,Long> profile() {
        return java.util.Map.of("buildNs",buildNs,"firstNs",firstNs,"maxNs",maxNs,"maxTick",maxTick,
                "hits",hits,"evictions",evictions,"budgetStops",limited,"peakFields",(long)peakFields,"peakVisits",(long)peakVisits);
    }
    SwarmNavigator(MarchAlgorithm.Corridor algorithm) { this.algorithm=algorithm; }

    Aim plan(WaveRun.Actor actor,long tick,WaveFlow.Sweep live) {
        var g=actor.group;
        var driver=g.driver;
        if (revision!=g.revision) { fields.clear(); revision=g.revision; }
        var key=new Key(actor.cursor,actor.mob.getBbWidth(),actor.mob.getBbHeight());
        Stored s=fields.get(key);
        if (s==null || tick-s.tick>=40) {
            if (built==tick) { waits++; return WAIT; }
            built=tick;
            long start=System.nanoTime();
            var corridor=g.journey.corridor(g,actor.cursor);
            s=new Stored(tick,g.journey.field(corridor,key.width/2.,key.height));
            builds++;
            fields.put(key,s);
            if (fields.size()>24) { fields.pollFirstEntry(); evictions++; }
            long elapsed=System.nanoTime()-start;
            buildNs+=elapsed;
            if (builds==1) firstNs=elapsed;
            if (elapsed>maxNs) { maxNs=elapsed; maxTick=tick; }
            peakFields=Math.max(peakFields,fields.size());
            peakVisits=Math.max(peakVisits,s.field.visits());
            if (s.field.status==SwarmField.Status.BUDGET) limited++;
        } else hits++;
        var field=s.field;
        var from=actor.mob.position();
        var cell=field.steeringCell(from);
        var status=field.at(cell);
        if (status!=SwarmField.Status.READY) return null;
        var section=field.section;
        BlockPos to=cell;
        if (field.cost(cell)>0) {
            var choices=field.choices(cell);
            if (choices.isEmpty()) return null;
            var options=choices.stream().map(c -> new MarchAlgorithm.Edge(c.to(),c.step(),c.total())).toList();
            var step=new MarchAlgorithm.FieldStep(tick,revision,actor.cursor,actor.member(),driver.members(),cell,field.cost(cell),options);
            int selected;
            try { selected=algorithm instanceof SwarmPreference p ? p.choose(step,field) : algorithm.choose(step); }
            catch (RuntimeException e) {
                driver.failed=true;
                org.slf4j.LoggerFactory.getLogger(SwarmNavigator.class).warn("Disabling {} for this group",driver.id,e);
                return null;
            }
            if (selected==-1) return null;
            if (selected<0 || selected>=choices.size()) { driver.proposed++; driver.rejected++; return null; }
            to=choices.get(selected).to();
        }
        BlockPos exit=field.cost(to)==0 ? to : null;
        Vec3 wanted=Vec3.atBottomCenterOf(to);
        if (exit!=null && !section.terminal) {
            var through=section.exitAim(from,exit);
            if (live.path(from,through).check()==FlatTerrain.Check.OK) wanted=through;
        }
        driver.proposed++;
        if (from.distanceToSqr(wanted)<1e-8 || live.path(from,wanted).check()!=FlatTerrain.Check.OK) {
            var align=corner(from,cell,wanted,live);
            if (align!=null) {
                driver.accepted++;
                return new Aim(section,align,null); // no gate credit for alignment
            }
            driver.rejected++;
            if (tick-s.tick>=5) fields.remove(key);
            return null;
        }
        driver.accepted++;
        return new Aim(section,wanted,exit);
    }

    static Vec3 corner(Vec3 from,BlockPos cell,Vec3 wanted,WaveFlow.Sweep live) {
        var center=Vec3.atBottomCenterOf(cell);
        if (from.y!=center.y || wanted.y!=center.y || from.distanceToSqr(center)<.001
                || wanted.distanceToSqr(center)<.25 || live.path(from,center,wanted).check()!=FlatTerrain.Check.OK) return null;
        return center;
    }

    SwarmField current(WaveRun.Actor actor) {
        var stored=fields.get(new Key(actor.cursor,actor.mob.getBbWidth(),actor.mob.getBbHeight()));
        return stored==null ? null : stored.field;
    }

    static final class Motion {
        MarchNavigation.FlowStep issued;
        Aim aim;
        long post=Long.MIN_VALUE;
        int stalled;
        void observe(long tick, MarchNavigation.FlowStep actual, boolean powered, Vec3 pose) {
            if (actual==null || actual!=issued || !powered) { issued=null; stalled=0; return; }
            if (post!=tick-1) stalled=0;
            post=tick;
            stalled=actual.from().distanceTo(actual.to())-pose.distanceTo(actual.to())>=.025 ? 0 : stalled+1;
        }
        boolean passed(WaveRun.Actor a,long tick,WaveFlow.Sweep live) {
            if (issued==null || post!=tick-1 || a.postTick!=post || aim.exit==null) return false;
            var section=aim.section;
            var pose=a.lastPosition;
            if (section.terminal) {
                // Only expose the last leg; actual arrival needs the unchanged WaveRun.reached test.
                return section.revision==a.group.revision && section.cursor==a.cursor && a.cursor<section.end
                        && pose.distanceToSqr(aim.wanted)<=1 && issued.from().distanceToSqr(pose)<=4
                        && live.path(issued.from(),pose,aim.wanted).check()==FlatTerrain.Check.OK;
            }
            return section.crossed(a.group.revision,a.cursor,issued.tick(),post,tick,issued.from(),pose,aim.exit,live);
        }
    }
}
