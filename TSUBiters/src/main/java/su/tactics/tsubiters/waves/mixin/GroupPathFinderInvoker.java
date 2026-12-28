package su.tactics.tsubiters.waves.mixin;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.Target;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Invoke just the native search loop, without the public live Mob/Region adapter. */
@Mixin(PathFinder.class)
public interface GroupPathFinderInvoker {
    @Invoker("findPath")
    Path tsubiters$findGroupPath(ProfilerFiller profiler, Node start, Map<Target, BlockPos> targets,
                                float range, int accuracy, float visitMultiplier);
}
