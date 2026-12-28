package example.integration;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import su.tactics.retrogen.RetrogenApi;

/** Call from your own validated server-side action; nothing is registered by this example. */
public final class RestoreOnServerAction {
    private RestoreOnServerAction() {}

    public enum Outcome { APPLIED, NO_MANA, INVALID_ACTION, NOT_APPLIED, INTERRUPTED }

    public interface Mana {
        Hold tryHold(ServerPlayer player, int amount); // null if unavailable
        interface Hold extends AutoCloseable {
            void consume(); // settles a previously guaranteed hold; should not fail
            @Override void close(); // releases anything not consumed
        }
    }

    public static Outcome onValidatedAction(ServerPlayer player, BlockPos target, Mana mana) {
        var level = player.serverLevel();
        if (!level.getServer().isSameThread()) return Outcome.INVALID_ACTION;
        // Your event handler must authenticate the action and validate target reach/permissions.
        var chunk = new ChunkPos(target); // floor division, including negative block coordinates
        try (var hold = mana.tryHold(player, 20)) {
            if (hold == null) return Outcome.NO_MANA;
            var result = RetrogenApi.apply(level.getServer(),level.dimension(),chunk.x,chunk.z,RetrogenApi.Mode.RESTORE);
            if (result.status() == RetrogenApi.Status.APPLIED && result.blocksChanged() > 0) {
                hold.consume();
                return Outcome.APPLIED;
            }
            // No debit; surface interruptions to an operator rather than retrying them.
            return result.status() == RetrogenApi.Status.INTERRUPTED ? Outcome.INTERRUPTED : Outcome.NOT_APPLIED;
        }
    }
}
