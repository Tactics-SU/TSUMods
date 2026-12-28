package su.tactics.tsubiters.waves;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.LoggerFactory;
import su.tactics.tsubiters.NavigationConfig;
import su.tactics.tsubiters.api.MarchAlgorithm;
import su.tactics.tsubiters.api.RegisterMarchAlgorithms;

/** A server owns its factories. Groups own instances, never world or entity references. */
final class MarchAlgorithms {
    static final ResourceLocation CLASSIC = ResourceLocation.parse(NavigationConfig.CLASSIC);
    private final Map<ResourceLocation,Supplier<MarchAlgorithm>> factories;
    private ResourceLocation override;

    static MarchAlgorithms start() {
        return new MarchAlgorithms(event -> NeoForge.EVENT_BUS.post(event));
    }

    MarchAlgorithms(java.util.function.Consumer<RegisterMarchAlgorithms> post) {
        var entries = new LinkedHashMap<ResourceLocation,Supplier<MarchAlgorithm>>();
        entries.put(CLASSIC, Classic::new);
        entries.put(ResourceLocation.parse("tsubiters:swarm_flow"), () -> (MarchAlgorithm.Corridor) step -> 0);
        entries.put(ResourceLocation.parse("tsubiters:swarm_varied"), SwarmPreference::new);
        entries.put(ResourceLocation.parse("tsubiters:swarm_traffic"), () -> new SwarmPreference(false));
        entries.put(ResourceLocation.parse("tsubiters:swarm_soft"), () -> new SwarmPreference(true));
        for (var mode:LocalSteering.Mode.values()) {
            var id=ResourceLocation.fromNamespaceAndPath("tsubiters",mode.name().toLowerCase(java.util.Locale.ROOT));
            entries.put(id,()->new LocalSteering(mode));
        }
        var owner = Thread.currentThread();
        var open = new boolean[]{true};
        try {
            post.accept(new RegisterMarchAlgorithms((id, factory) -> {
                if (Thread.currentThread()!=owner || !open[0]) throw new IllegalStateException("registration closed");
                if (entries.putIfAbsent(id,factory)!=null) throw new IllegalArgumentException("duplicate march algorithm " + id);
            }));
        } finally { open[0]=false; }
        factories = Map.copyOf(entries);
    }

    Set<ResourceLocation> ids() { return factories.keySet(); }
    void select(ResourceLocation id) {
        if (id!=null && !factories.containsKey(id)) throw new IllegalArgumentException("unknown algorithm " + id);
        override=id;
    }
    ResourceLocation configured() {
        if (override!=null) return override;
        var id = NavigationConfig.marchSettings().algorithm();
        if (factories.containsKey(id)) return id;
        LoggerFactory.getLogger(MarchAlgorithms.class).warn("Unknown surface algorithm {}; using {}",id,CLASSIC);
        return CLASSIC;
    }
    Driver create(ResourceLocation id) {
        var factory = factories.get(id);
        if (factory == null) throw new IllegalArgumentException("unknown algorithm " + id);
        try { return new Driver(id, Objects.requireNonNull(factory.get())); }
        catch (RuntimeException ex) { throw new IllegalArgumentException("cannot create " + id,ex); }
    }

    /** The engine has already computed the K proposal and updated its per-actor motion witnesses. */
    private static final class Classic implements MarchAlgorithm {
        public Vec3 steer(Step step, Terrain terrain) { return step.classic(); }
    }

    static final class Driver {
        final ResourceLocation id;
        final SwarmNavigator navigator;
        private final MarchAlgorithm algorithm;
        private List<MarchAlgorithm.Member> members = List.of();
        private int remaining;
        long proposed, accepted, rejected, ns;
        boolean failed;

        Driver(ResourceLocation id, MarchAlgorithm algorithm) {
            this.id=id; this.algorithm=algorithm;
            navigator=algorithm instanceof MarchAlgorithm.Corridor c ? new SwarmNavigator(c) : null;
        }
        List<MarchAlgorithm.Member> members() { return members; }
        boolean custom() { return !failed && !CLASSIC.equals(id); }
        SwarmTraffic traffic() { return !failed && algorithm instanceof SwarmPreference p ? p.traffic : null; }
        Map<String,Object> summary() {
            var data=new LinkedHashMap<String,Object>(Map.of("id",id.toString(),"failed",failed,"proposed",proposed,"accepted",accepted,
                    "rejected",rejected,"compute_ns",ns,"fieldBuilds",navigator==null?0:navigator.builds,
                    "fieldWaits",navigator==null?0:navigator.waits,
                    "forks",algorithm instanceof SwarmPreference p ? p.forks : 0,
                    "alternatives",algorithm instanceof SwarmPreference p ? p.alternatives : 0));
            if (navigator!=null) data.put("fieldProfile",navigator.profile());
            data.put("softSkipped",traffic()==null ? 0 : traffic().skipped);
            return data;
        }
        void begin(List<MarchAlgorithm.Member> group) {
            members=List.copyOf(group);
            remaining=256;
        }

        private final class View implements MarchAlgorithm.Terrain {
            private final Thread owner = Thread.currentThread();
            private Supplier<SurfaceSweep.Access> source;
            private SurfaceSweep.Access map;
            View(Supplier<SurfaceSweep.Access> source) { this.source=source; }
            public int floor(int x,int z) {
                if (Thread.currentThread()!=owner || source==null || remaining==0) return NO_FLOOR;
                remaining--;
                if (map==null) map=source.get();
                var c=map.column(x,z);
                return c.check()==FlatTerrain.Check.OK && c.clear()>=2 ? c.y() : NO_FLOOR;
            }
            void close() { source=null; map=null; }
        }

        Vec3 aim(MarchAlgorithm.Step step, Supplier<SurfaceSweep.Access> terrain, WaveFlow.Sweep sweep) {
            var view=new View(terrain);
            long start=System.nanoTime();
            Vec3 to;
            try { to=algorithm.steer(step,view); }
            catch (RuntimeException ex) {
                failed=true;
                LoggerFactory.getLogger(MarchAlgorithms.class).warn("Disabling {} for this group; using Classic",id,ex);
                return step.classic();
            } finally { view.close(); ns+=System.nanoTime()-start; }
            if (to==null || to.equals(step.classic())) return step.classic();
            proposed++;
            var from=step.member().position();
            double distance=from.distanceToSqr(to);
            if (distance>1e-8 && distance<=16 && sweep.path(from,to).check()==FlatTerrain.Check.OK) {
                accepted++;
                return to;
            }
            rejected++;
            return step.classic();
        }

        WaveFlow.Plan steer(WaveRun.Actor actor, long tick, WaveFlow.Plan plan,
                            Supplier<SurfaceSweep.Access> terrain, WaveFlow.Sweep sweep) {
            if (!custom() || navigator!=null || plan.wanted()==null || plan.required().check()!=FlatTerrain.Check.OK) return plan;
            var f=plan.frame();
            var step=new MarchAlgorithm.Step(tick,actor.group.revision,actor.cursor,actor.member(),members,
                    actor.group.journey.point(actor.cursor),f.dx(),f.dz(),f.turn(),f.halfWidth(),plan.wanted());
            var aim=aim(step,terrain,sweep);
            return aim==plan.wanted() ? plan : new WaveFlow.Plan(f,aim,plan.required(),plan.shoulder());
        }
    }
}
