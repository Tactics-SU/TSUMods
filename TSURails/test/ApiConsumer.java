package example;

import java.util.Optional;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import su.tactics.tsurails.api.Rails;

public class ApiConsumer {
    public static boolean wrongWay(BlockState rail, Direction direction) {
        return Rails.inspect(rail).map(v -> !v.allowsDirection(direction)).orElse(false);
    }
    public static void main(String[] args) {
        var arrow = new Rails.View(Rails.Kind.CHAIN_SIGNAL, Optional.of(Direction.SOUTH), Rails.Lamp.RED, true, true);
        assert arrow.allowsDirection(Direction.SOUTH) && !arrow.allowsDirection(Direction.NORTH);
        assert arrow.powered() && arrow.lamp()==Rails.Lamp.RED;
        var junction = new Rails.View(Rails.Kind.JUNCTION, Optional.empty(), Rails.Lamp.NONE, false, false);
        assert junction.allowsDirection(Direction.WEST) && !junction.allowsDirection(Direction.UP);
        System.out.println("API consumer passed");
    }
}
