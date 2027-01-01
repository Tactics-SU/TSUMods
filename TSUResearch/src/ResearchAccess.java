package su.tactics.research.api;

import java.util.*;
import java.util.function.IntUnaryOperator;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BlockEntity;
import su.tactics.research.Research;
import su.tactics.research.Work;

public final class ResearchAccess {
    private ResearchAccess() {}
    /** Optional capability for automatic work. Missing means no declared level. */
    public static final ResourceLocation LAB_LEVEL=ResourceLocation.parse("tsuresearch:lab_level");
    /** Server thread. Immutable FIFO snapshot: technology -> total completed cycles. */
    public static Map<ResourceLocation,Integer> queue(ServerPlayer player) {
        return Research.queue(player);
    }

    /** One call per controller per server tick. Supply receives remaining demand for the current stage (0 if idle)
     * and returns actual units delivered; must not modify inventory, research or ownership.
     * Input must be a dedicated mutable container. Cycle progress travels with the BE.
     * At most one stage per call. Legacy costs still request the remainder of one cycle. */
    public static int tick(BlockEntity controller, UUID placer, Container input, ResourceLocation field,
                           Map<ResourceLocation,Integer> capabilities, IntUnaryOperator supply) {
        return Work.automatic(controller,placer,input,Objects.requireNonNull(field),capabilities,supply);
    }
}
