package tsu.geology.mod.api;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import tsu.geology.mod.CoreBox;

/** Immutable historical observation. Both logical sides, game thread, no world access.
 * Overworld only. Vertical down from collar (depth 0), metres inclusive; time in game ticks.
 * Material: +resource ID, soil, rock, hard, air, fluid, lost. Not an assay or proof of ownership.
 */
public record CoreSample(UUID sample,UUID well,BlockPos collar,long time,boolean bottom,List<Interval> intervals){
    public CoreSample {collar=collar.immutable();intervals=List.copyOf(intervals);}
    public record Interval(int from,int to,String material){}
    public int lastDepth(){return intervals.getLast().to();}
    public static Optional<CoreSample> read(ItemStack stack){
        return stack.getItem() instanceof CoreBox box?box.observation(stack):Optional.empty();
    }
}
