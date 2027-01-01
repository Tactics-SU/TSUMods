package su.tactics.tsuwrench;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import su.tactics.tsuwrench.nc.NcProcessorAdapter;
import su.tactics.tsuwrench.mi.IndustrialMachineAdapter;
import su.tactics.tsuwrench.mi.IndustrialPartAdapter;

public record BlockAdapters(List<Adapter> adapters) {
    public BlockAdapters {
        adapters = List.copyOf(adapters);
    }

    static BlockAdapters pinnedAdapters() {
        var adapters = new ArrayList<Adapter>();
        if (NcCompatibility.enabled()) adapters.add(new NcProcessorAdapter());
        if (IndustrialCompatibility.mi()) {
            IndustrialMachineAdapter.register(adapters);
            IndustrialPartAdapter.register(adapters);
        }
        adapters.add(new PickupSimple());
        adapters.add(new ExternalAdapters());
        return new BlockAdapters(adapters);
    }

    /** Read-only selection; never guesses based on registration order. */
    Adapter select(Level level, BlockPos pos) {
        return uniqueMatch(adapters, adapter -> adapter.matches(level, pos));
    }

    static <T> T uniqueMatch(List<T> candidates, Predicate<T> match) {
        T chosen = null;
        for (T candidate : candidates) {
            if (match.test(candidate)) {
                if (chosen != null) throw new IllegalStateException("Overlapping wrench adapters");
                chosen = candidate;
            }
        }
        return chosen;
    }

    public interface Adapter {
        default boolean industrial() { return false; }
        boolean matches(Level level, BlockPos pos);
        boolean dismantle(ServerPlayer player, BlockPos pos);
    }
}
