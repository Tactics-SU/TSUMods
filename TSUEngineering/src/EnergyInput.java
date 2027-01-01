package su.tactics.engineering;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

final class EnergyInput extends EnergyBuffer {
    static final class Face extends EnergyBuffer.Face {
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state){return new EnergyInput(pos,state);}
    }
    EnergyInput(BlockPos pos,BlockState state){super(Parts.ENERGY_TYPE.get(),pos,state);}
    @Override int capacity(){return ElectricDrive.INPUT_CAP.getAsInt();}
}
