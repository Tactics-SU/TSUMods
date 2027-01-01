package su.tactics.drones.api;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import su.tactics.drones.Orders;

/** Trusted server integrations only. Absolute positions in the actor's current dimension. */
public final class DroneOrders {
    private DroneOrders() {}

    public record Cell(BlockPos pos, BlockState state) {
        public Cell { pos = pos.immutable(); java.util.Objects.requireNonNull(state); }
    }

    public sealed interface Result permits Accepted, Rejected {}
    public record Accepted(int jobId) implements Result {}
    public record Rejected(String reason) implements Result {}

    /** One stable confirmation per submission. Call on the logical server thread. */
    public static Result submit(ServerPlayer actor, UUID confirmation, List<Cell> cells) {
        return Orders.submit(actor, confirmation, List.copyOf(cells));
    }
}
