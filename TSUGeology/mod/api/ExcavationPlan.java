package tsu.geology.mod.api;

import java.util.List;
import java.util.Objects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import tsu.geology.mod.ExcavationSurvey;

/** Snapshot v1. Only OK has targets. List order has no routing semantics. */
public record ExcavationPlan(Status status,List<ExcavationZone> zones){
    public enum Status { OK, EMPTY, UNAVAILABLE }
    public ExcavationPlan {
        Objects.requireNonNull(status);zones=List.copyOf(zones);
        if((status==Status.OK)==zones.isEmpty())throw new IllegalArgumentException("Status does not match zones");
    }
    /** Call once on the Overworld server thread after checking permissions, when issuing
     * or replacing a document. Pass main inventory + offhand, not the whole world archive.
     * Stacks are neither retained nor changed. Do not replace a document on non-OK. */
    public static ExcavationPlan estimate(ServerPlayer player,List<ItemStack> presented){
        return ExcavationSurvey.estimate(player,presented);
    }
}
