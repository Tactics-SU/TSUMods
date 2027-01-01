package tsu.geology.mod.api;

import net.minecraft.core.BlockPos;

/** Absolute Overworld block coordinates, inclusive on all axes. Higher priority wins
 * in overlaps. A target, not a resource guarantee, path constraint or mining permit. */
public record ExcavationZone(BlockPos min,BlockPos max,int priority){
    public ExcavationZone {
        min=min.immutable();max=max.immutable();
        if(min.getX()>max.getX()||min.getY()>max.getY()||min.getZ()>max.getZ()
                ||min.getY() < -64||max.getY()>319)throw new IllegalArgumentException("Invalid excavation bounds");
    }
}
