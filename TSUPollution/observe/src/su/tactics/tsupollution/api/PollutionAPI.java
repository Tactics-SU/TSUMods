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
    /** Chunk XZ, damage in [0,1]. */
    public static Air air(ServerLevel level,int chunkX,int chunkZ) {
        check(level);
        var state=Observe.state(level);
        return new Air(state.field().concentration(chunkX,chunkZ),state.damageAt(chunkX,chunkZ));
    }
}
