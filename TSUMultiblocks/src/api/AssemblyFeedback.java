package su.tactics.multiblocks.api;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import su.tactics.multiblocks.api.Inspection.Status;

/**
 * One transient instance per controller BE. Server thread only, no polling or persistence.
 * Pass actual structural status once per tick, never demand, RPM, visibility or recipe state.
 */
public final class AssemblyFeedback {
    private final History history=new History();

    /** Actual placement only (setPlacedBy), never construction or deserialization. */
    public void placed(ServerLevel level){
        history.placed(time(level));
    }

    /** The anchor is the world position corresponding to plan.origin(). */
    public void observe(ServerLevel level,Blueprint plan,BlockPos anchor,Direction front,Status status){
        emit(level,plan,anchor,front,history.observe(time(level),Objects.requireNonNull(status)));
    }

    /** Actual controller replacement, before BE removal. Never call from setRemoved. */
    public void removed(ServerLevel level,Blueprint plan,BlockPos anchor,Direction front){
        emit(level,plan,anchor,front,history.removed(time(level)));
    }

    private static long time(ServerLevel level){
        if(!level.getServer().isSameThread()) throw new IllegalStateException("Server thread only");
        return level.getGameTime();
    }

    enum Change { NONE, START, STOP }

    static final class History {
        private Status last=Status.UNLOADED;
        private long tick=Long.MIN_VALUE;
        private boolean fresh;

        void placed(long now){
            last=Status.INVALID;
            fresh=true;
            tick=now;
        }

        Change observe(long now,Status current){
            // A gap or unknown status breaks continuity. Placement alone can seed
            // an INVALID baseline and be observed in the very same tick.
            if(now==tick && !fresh && current!=Status.UNLOADED) return Change.NONE;
            var before=last;
            boolean continuous=now==tick+1 || fresh && now==tick;
            fresh=false;
            tick=now;
            last=current;
            if(!continuous || before==current || before==Status.UNLOADED || current==Status.UNLOADED)
                return Change.NONE;
            return current==Status.VALID?Change.START:Change.STOP;
        }

        Change removed(long now){
            boolean stop=last==Status.VALID && (now==tick || now==tick+1);
            last=Status.UNLOADED;
            fresh=false;
            tick=now;
            return stop?Change.STOP:Change.NONE;
        }
    }

    private static void emit(ServerLevel level,Blueprint plan,BlockPos anchor,Direction front,Change change){
        if(change==Change.NONE) return;
        boolean start=change==Change.START;
        level.playSound(null,anchor,start?SoundEvents.IRON_TRAPDOOR_CLOSE:SoundEvents.BEACON_DEACTIVATE,
            SoundSource.BLOCKS,.58f,start?1.35f:1.15f);
        for(var p:points(plan,anchor,front)){
            if(start) level.sendParticles(ParticleTypes.ELECTRIC_SPARK,p.x,p.y,p.z,3,.09,.09,.09,.025);
            else level.sendParticles(ParticleTypes.SMOKE,p.x,p.y,p.z,2,.08,.08,.08,.012);
        }
    }

    // One point just outside each selected surface block, at most 24 broadcasts.
    // Use the blueprint, not the world: parts may already be gone, chunks must not load.
    static List<Vec3> points(Blueprint plan,BlockPos anchor,Direction front){
        var parts=new HashSet<BlockPos>();
        for(var c:plan.cells()) if(c.kind()==Blueprint.Kind.PART) parts.add(plan.world(anchor,front,c));
        var surface=new ArrayList<Vec3>();
        var bounds=new net.minecraft.world.phys.AABB(anchor);
        for(var pos:parts) bounds=bounds.minmax(new net.minecraft.world.phys.AABB(pos));
        var center=bounds.getCenter();
        for(var c:plan.cells()){
            if(c.kind()!=Blueprint.Kind.PART) continue;
            var pos=plan.world(anchor,front,c);
            Vec3 best=null;
            for(var side:List.of(front,front.getOpposite(),front.getClockWise(),front.getCounterClockWise(),Direction.UP,Direction.DOWN)){
                if(parts.contains(pos.relative(side))) continue;
                var point=Vec3.atCenterOf(pos).relative(side,.56);
                if(best==null || point.distanceToSqr(center)>best.distanceToSqr(center)) best=point;
            }
            if(best!=null) surface.add(best);
        }
        if(surface.size()<=24) return surface;
        var samples=new ArrayList<Vec3>(24);
        for(int i=0;i<24;i++) samples.add(surface.get(i*(surface.size()-1)/23));
        return samples;
    }
}
