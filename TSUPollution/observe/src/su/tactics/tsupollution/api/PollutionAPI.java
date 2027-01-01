package su.tactics.tsupollution.api;

import java.util.Objects;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import su.tactics.tsupollution.observe.Combustion;
import su.tactics.tsupollution.observe.Observe;

/** v1. Server thread only. No chunk loads. Reports are additive: one owner per consumption. */
public final class PollutionAPI {
    private PollutionAPI() {}

    /** Read-only on the server thread. Capacities in mass/min, not actual uptake. Damage 0..1. */
    public record Land(long step,double damage,double healthy,double effective,boolean estimated) {}
    public static Land land(ServerLevel level,int cx,int cz) {
        check(level);
        var state=Observe.state(level);
        var field=state.field(); var profile=field.profile(cx,cz);
        double base=profile.absorptionPerMinute();
        double factor=field.efficiency(cx,cz);
        return new Land(field.publishedAt(),(1-factor)/.75,base,base*factor,profile.estimated());
    }
    public enum Kind { ITEM, FLUID, GAS }
    public record Air(double concentration,double damage) {}
    private static void check(ServerLevel level) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("Server thread required");
    }
    /** One committed burn. Units: items, mB, or chemical units. Heat: furnace ticks/unit, zero if unknown.
     * Gas tags come from the addon. True if handled (including a zero factor). */
    public static boolean burn(ServerLevel level,BlockPos pos,ResourceLocation machine,Kind kind,ResourceLocation fuel,
                               double amount,double heat,Predicate<ResourceLocation> gasTags) {
        check(level);
        Objects.requireNonNull(pos);Objects.requireNonNull(machine);Objects.requireNonNull(kind);
        Objects.requireNonNull(fuel);Objects.requireNonNull(gasTags);
        return Combustion.report(level,pos,machine,"addon",kind,fuel,amount,heat,gasTags);
    }
    /** Pure calculation before the global multiplier. Does not report an emission. */
    public static double burnDose(double amount,double ticksPerUnit,double factor) {
        if(!Double.isFinite(factor)||factor<0)throw new IllegalArgumentException("factor");
        return Combustion.dose(amount,ticksPerUnit,factor);
    }
    /** A recent atmospheric release, not a machine or permission to destroy a block.
     * target is the surviving block. face points into the opening. dose20 is the
     * actual scaled dose in the last 20 observed ticks, not raw industrial PE. */
    public record Exhaust(BlockPos target,net.minecraft.core.Direction face,boolean leak,
                          double dose20,long ageTicks,Status status) {}
    public enum Status { ACTIVE, STALE, UNKNOWN }
    /** Immutable recent observations in one target chunk, server thread only.
     * Up to 100 ticks of history, not persisted. Recheck before acting. */
    public static java.util.List<Exhaust> exhausts(ServerLevel level,int chunkX,int chunkZ) {
        check(level);
        return Observe.state(level).exhausts(level,chunkX,chunkZ);
    }
    /** Posted on NeoForge.EVENT_BUS immediately before an actual transport step.
     * Request at most once per dimension/chunk/id. Do not retain the event. */
    public static final class DemandEvent extends net.neoforged.bus.api.Event {
        @FunctionalInterface public interface Submit {
            boolean add(int cx,int cz,ResourceLocation id,double perMinute);
        }
        private final ServerLevel level;
        private final long step;
        private Submit submit;
        public DemandEvent(ServerLevel level,long step,Submit submit){
            this.level=level;this.step=step;this.submit=submit;
        }
        public ServerLevel level(){return level;}
        public long step(){return step;}
        public boolean request(int cx,int cz,ResourceLocation id,double perMinute){
            check(level);
            if(submit==null)throw new IllegalStateException("request window closed");
            return submit.add(cx,cz,Objects.requireNonNull(id),perMinute);
        }
        public static void dispatch(ServerLevel level,long step,Submit submit){
            var event=new DemandEvent(level,step,submit);
            try {net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);}
            finally {event.submit=null;}
        }
    }
    public record Receipt(long step,double dose) {}
    /** Last completed step only. Empty if not requested; a zero allocation is a receipt.
     * Reading is non-destructive. Credit each accepted (dimension,chunk,id,step) once. */
    public static java.util.Optional<Receipt> receipt(ServerLevel level,int cx,int cz,ResourceLocation id){
        check(level);
        return Observe.state(level).receipt(cx,cz,id);
    }
    /** Centre of a release cell, recent smoothed dose/minute and age in model ticks. */
    public record Spot(double x,double y,double z,double intensity,long ageTicks) {}
    public record Spots(long step,java.util.List<Spot> entries,boolean truncated){
        public Spots {entries=java.util.List.copyOf(entries);}
    }
    /** One chunk, stable cell order (not strongest first), no terrain reads. */
    public static Spots hotspots(ServerLevel level,int cx,int cz,int limit){
        check(level);
        if(limit<1 || limit>4096)throw new IllegalArgumentException("limit 1..4096");
        var field=Observe.state(level).field();
        var result=field.hotspots().detail(cx,cz,limit);
        return new Spots(result.tick(),result.entries().stream().map(s->
                new Spot(s.x(),s.y(),s.z(),s.recent(),field.elapsed()-s.lastTick())).toList(),result.truncated());
    }
    /** Chunk XZ, damage in [0,1]. */
    public static Air air(ServerLevel level,int chunkX,int chunkZ) {
        check(level);
        var state=Observe.state(level);
        return new Air(state.field().concentration(chunkX,chunkZ),state.damageAt(chunkX,chunkZ));
    }
}
