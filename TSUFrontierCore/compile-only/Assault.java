package su.tactics.tsubiters.api;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Compile-only surface consumed by Core. Never package this class. */
public final class Assault {
    private Assault() {}
    public record Result(boolean accepted, UUID series, String message) {}

    public static Result start(ServerLevel level, BlockPos origin, BlockPos deployment,
                               BlockPos target, int size) {
        throw new UnsupportedOperationException();
    }
}
