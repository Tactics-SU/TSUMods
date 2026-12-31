package dk.trains.wagon.infrastructure;

import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.BlockSetType;

// A hinged door deliberately has no Create platform movement behaviour.
final class ServiceDoor extends DoorBlock {
    ServiceDoor(Properties properties) {
        super(BlockSetType.OAK, properties);
    }
}
