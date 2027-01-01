package su.tactics.engineering.api;

import java.util.List;
import net.minecraft.core.BlockPos;

/** Server snapshot in the source dimension. Reachability is not authorization. */
public record DataNetwork(State state, List<BlockPos> peers) {
    public enum State { ONLINE, NO_PORT, INVALID, UNAVAILABLE, PARTIAL, LIMIT }
    public DataNetwork {
        peers=peers.stream().map(BlockPos::immutable).distinct().sorted().toList();
    }
}
