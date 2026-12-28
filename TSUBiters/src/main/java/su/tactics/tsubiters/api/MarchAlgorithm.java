package su.tactics.tsubiters.api;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Server thread only. One instance per marching group. Propose feet coordinates, never move an entity.
 * Returning null keeps Classic. A suggestion must still pass the server's live body and window checks. */
@FunctionalInterface
public interface MarchAlgorithm {
    record Member(int slot, Vec3 position, Vec3 velocity, double width, double height) {}
    record Step(long tick, int revision, int cursor, Member member, List<Member> group,
                BlockPos gate, int dx, int dz, boolean turn, double halfWidth, Vec3 classic) {
        public Step { group = List.copyOf(group); gate = gate.immutable(); }
    }
    /** Advisory only, valid during this call. Unknown, outside budget and unsuitable all mean NO_FLOOR. */
    interface Terrain {
        int NO_FLOOR = Integer.MIN_VALUE;
        int floor(int x, int z);
    }
    Vec3 steer(Step step, Terrain terrain);

    /** Optional independent field planner. Called BEFORE Classic's mandatory spine.
     * Choose an index in the immutable list of downhill edges; -1 delegates to Classic.
     * Costs are local units (10 per horizontal block), not permission to move. */
    @FunctionalInterface
    interface Corridor extends MarchAlgorithm {
        int choose(FieldStep step);
        @Override default Vec3 steer(Step step, Terrain terrain) { return null; }
    }
    record Edge(BlockPos to, int step, int total) {
        public Edge { to=to.immutable(); }
    }
    record FieldStep(long tick, int revision, int cursor, Member member, List<Member> group,
                     BlockPos cell, int cost, List<Edge> choices) {
        public FieldStep { group=List.copyOf(group); cell=cell.immutable(); choices=List.copyOf(choices); }
    }
}
