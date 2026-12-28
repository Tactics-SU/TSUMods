package su.tactics.tsubiters.waves;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import su.tactics.tsubiters.NavigationConfig.Corrections;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;

/** Optional physical corrections, not native path recovery. Never advances a route cursor. */
final class SwarmRecovery {
    enum Mode { MICRO, LOCAL, TAIL }
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(SwarmRecovery.class);
    private final Corrections settings;
    private long frame=Long.MIN_VALUE;
    private int probes;
    SwarmRecovery(Corrections settings) { this.settings=settings; }

    static final class State {
        int stalled,revision,cursor;
        long last=Long.MIN_VALUE, next, corrected=Long.MIN_VALUE;
        Vec3 anchor;
        MarchAlgorithms.Driver driver;
        void observe(long tick,int rev,int section,boolean driven,boolean waiting,Vec3 from,Vec3 to) {
            if (tick!=last+1 || revision!=rev || cursor!=section || !driven && !waiting) reset();
            last=tick; revision=rev; cursor=section;
            if (anchor!=null && anchor.distanceToSqr(to)>.2*.2) reset();
            if (!driven) return;
            if (anchor==null) anchor=from;
            if (anchor.distanceToSqr(to)>.2*.2) { reset(); return; }
            stalled++;
        }
        void reset() { stalled=0; anchor=null; }
        Mode due(Corrections cfg,long tick) {
            if (last!=tick-1 || tick<next) return null;
            if (cfg.tail() && stalled>=48) return Mode.TAIL;
            if (cfg.local() && stalled>=44) return Mode.LOCAL;
            if (cfg.micro() && stalled>=16) return Mode.MICRO;
            return null;
        }
    }

    void post(WaveRun.Actor a,long tick,Vec3 pose) {
        var state=a.correction;
        if (!settings.enabled()) return;
        if (state.driver!=a.group.driver) { state.reset(); state.driver=a.group.driver; }
        boolean driven=a.swarm.issued!=null && a.swarm.post==tick && a.mob.onGround() && !a.mob.isInLiquid();
        state.observe(tick,a.group.revision,a.cursor,driven,"WAIT_SWARM_FIELD".equals(a.reason),
                driven ? a.swarm.issued.from() : pose,pose);
    }

    static Check clear(SurfaceSweep.Access world,double half,double height,Vec3 from,Vec3 to) {
        if (from.y!=Math.rint(from.y) || from.y!=to.y || from.distanceToSqr(to)>36
                || from.x!=to.x && from.z!=to.z) return Check.HEIGHT;
        var proof=SurfaceSweep.span(world,half,height,from,to,null,-1,-1);
        return proof==Check.OK ? world.edgeBody(half,from.y,from.y+height,from,to) : proof;
    }

    // Only follow the selected straight downhill run, never skip an exit, turn or stair.
    static boolean connected(SwarmField field,Vec3 from,Vec3 to) {
        var section=field.section;
        if (section.terminal || from.y!=to.y) return false;
        var p=BlockPos.containing(from); var end=BlockPos.containing(to);
        for (int i=0;i<=6;i++) {
            if (field.at(p)!=SwarmField.Status.READY || field.cost(p)==0) return false;
            if (p.equals(end)) return true;
            var next=p.offset(section.dx,0,section.dz);
            if (field.choices(p).stream().noneMatch(c->c.to().equals(next))) return false;
            p=next;
        }
        return false;
    }

    static double tailDistance(double gap) { return gap>=8 && gap<=12 ? Math.min(6,gap-3) : 0; }
    private static double tail(WaveRun.Actor a,SwarmCorridor section,long tick) {
        double nearest=Double.POSITIVE_INFINITY;
        for(var peer:a.group.members) if (peer!=a && peer.outcome==WaveRun.Outcome.IN_FLIGHT) {
            if (!peer.readyForMove || peer.postTick!=tick-1 || peer.lastPosition==null) return 0;
            var delta=peer.lastPosition.subtract(a.lastPosition);
            double ahead=delta.x*section.dx+delta.z*section.dz;
            if (ahead<8) return 0;
            if (delta.y==0 && Math.abs(delta.x*section.dz-delta.z*section.dx)<=3) nearest=Math.min(nearest,ahead);
        }
        return tailDistance(nearest);
    }

    private static String refusal(WaveRun run,WaveRun.Actor a,MarchWindow.View view,SwarmNavigator.Aim aim,
                                  Mode mode,Vec3 from,Vec3 to) {
        var b=a.mob; var section=aim.section();
        if (!b.isAlive() || b.isRemoved() || run.level.getEntity(a.id)!=b || !run.ledger.owns(b) || !b.waveMarching()
                || a.group.phase!=WaveRun.Phase.MARCH || a.outcome!=WaveRun.Outcome.IN_FLIGHT || !a.readyForMove
                || !from.equals(a.lastPosition) || !b.onGround() || b.isInLiquid() || b.isPassenger() || b.isVehicle()
                || b.fallDistance>0 || b.isNoAi() || b.isOnFire()) return "ENTITY_GATE";
        if (b.waveRaid() || b.getTarget()!=null || b.hurtTime>0 || b.getLastHurtByMob()!=null
                || from.distanceToSqr(run.target)<=16*16 || to.distanceToSqr(run.target)<=16*16) return "COMBAT_OR_APPROACH";
        if (mode==Mode.TAIL) {
            if (from.equals(to)) return "NO_SEPARATED_TAIL";
            for(var player:run.level.players()) {
                // Reject both loaded chunks and the camera neighbourhood, including spectator cameras.
                if (player.getCamera().position().distanceToSqr(from)<128*128) return "VISIBLE";
                for(int i=0;i<=6;i++) {
                    var at=BlockPos.containing(from.lerp(to,i/6.));
                    if (player.getChunkTrackingView().contains(at.getX()>>4,at.getZ()>>4)) return "VISIBLE";
                }
            }
        }
        var dir=aim.wanted().subtract(from);
        var field=a.group.driver.navigator.current(a);
        if (field==null || field.section!=section || a.cursor!=section.cursor || a.group.revision!=section.revision
                || dir.y!=0 || dir.x*section.dx+dir.z*section.dz<.2 || Math.abs(dir.x*section.dz-dir.z*section.dx)>.25
                || !connected(field,from,to)) return "NOT_STRAIGHT_PREFIX";
        var live=new SurfaceWorld(run.level,run.terrain.bounds,view.allowed(),true,b);
        var check=live.correction(b.getBbWidth()/2.,b.getBbHeight(),from,to);
        return check==Check.OK ? null : "SWEEP_"+check;
    }

    boolean attempt(WaveRun run,WaveRun.Actor a,MarchWindow.View view,long tick,SwarmNavigator.Aim aim) {
        var s=a.correction;
        if (!settings.enabled() || s.driver!=a.group.driver || s.revision!=a.group.revision || s.cursor!=a.cursor
                || !a.group.driver.id.getNamespace().equals("tsubiters")) return false;
        var mode=s.due(settings,tick);
        if (mode==null) return false;
        if (frame!=tick) { frame=tick; probes=0; }
        if (probes++>=2) return false;
        var section=aim.section(); var b=a.mob; var from=b.position();
        double length=switch(mode) { case MICRO -> .35; case LOCAL -> 1.5; case TAIL -> tail(a,section,tick); };
        var to=from.add(length*section.dx,0,length*section.dz);
        String denied=refusal(run,a,view,aim,mode,from,to);
        int drives=s.stalled;
        if (denied==null) {
            b.getNavigation().stop(); a.flowPermit=null; a.flow.commanded=null;
            a.swarm.issued=null; a.swarm.stalled=0;
            b.setPos(to); b.setDeltaMovement(Vec3.ZERO);
            s.corrected=tick; s.next=tick+100; s.reset();
        } else s.next=tick+12;
        var result=denied==null ? "APPLIED" : denied;
        var data=Map.<String,Object>of("reason","SWARM_CORRECTION","mode",mode.name(),"basis","STALLED_DRIVES",
                "drives",drives,"from",LocalSweep.xyz(from),"candidate",LocalSweep.xyz(to),"after",LocalSweep.xyz(b.position()),
                "distance",from.distanceTo(b.position()),"result",result,"route_cursor",a.cursor);
        if (run.metrics.enabled()) run.metrics.event(tick,a.scope(),WaveMetrics.Kind.MEMBER_TRIGGER,List.of(),data);
        LOG.info("SwarmRecovery tick={} actor={} {}",tick,a.id,data);
        return denied==null;
    }
}
