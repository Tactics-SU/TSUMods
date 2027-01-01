package su.tactics.tsurails.api;

import java.util.Optional;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import su.tactics.tsurails.TSURails;

/** Read-only snapshot API, both sides after block registration. No level or ticket access. */
public final class Rails {
    private Rails() {}
    public enum Kind { JUNCTION, ONE_WAY, SIGNAL, CHAIN_SIGNAL }
    public enum Lamp { NONE, RED, GREEN }
    /** Powered and lamp describe the display, never a reservation or permission to enter. */
    public record View(Kind kind, Optional<Direction> arrow, Lamp lamp, boolean boosted, boolean powered) {
        /** Directional restriction only; does not test connected track or signal clearance. */
        public boolean allowsDirection(Direction travel) {
            return travel.getAxis().isHorizontal() && (arrow.isEmpty() || arrow.get() == travel);
        }
    }
    /** Empty for other rails, the buffer stop and all non-rail blocks. */
    public static Optional<View> inspect(BlockState state) {
        Kind kind;
        if (state.is(TSURails.CROSSING.get()) || state.is(TSURails.CROSSING_BOOST.get())) kind = Kind.JUNCTION;
        else if (state.is(TSURails.ARROW.get()) || state.is(TSURails.BOOST.get())) kind = Kind.ONE_WAY;
        else if (state.is(TSURails.SIGNAL.get()) || state.is(TSURails.SIGNAL_BOOST.get())) kind = Kind.SIGNAL;
        else if (state.is(TSURails.CHAIN.get()) || state.is(TSURails.CHAIN_BOOST.get())) kind = Kind.CHAIN_SIGNAL;
        else return Optional.empty();
        var power = state.getOptionalValue(BlockStateProperties.POWERED);
        var lamp = state.getOptionalValue(BlockStateProperties.LIT).map(on -> on ? Lamp.GREEN : Lamp.RED);
        return Optional.of(new View(kind, state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING),
            lamp.orElse(Lamp.NONE), power.isPresent(), power.orElse(false)));
    }
}
