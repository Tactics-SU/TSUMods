package dk.trains.wagon.infrastructure;

import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.foundation.fluid.SmartFluidTank;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

// A single fixed-volume controller per shell, with Create's normal mounted storage.
public final class Vessel extends Block implements EntityBlock {
    static final int TOTAL = 1_024_000;
    static final IntegerProperty COUNT = IntegerProperty.create("vessels", 1, 4);

    Vessel(Properties props) {
        super(props);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(COUNT);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Tank(pos, state);
    }

    public static final class Tank extends FluidTankBlockEntity {
        Tank(BlockPos pos, BlockState state) {
            super(Trains.TANK.get(), pos, state);
        }

        private int volume() {
            return TrainConfig.fluid() / getBlockState().getValue(COUNT);
        }

        // A client may receive a replacement at the same position in one tick
        // and reuse the block entity for a different number of vessels.
        @Override
        public void setBlockState(BlockState state) {
            super.setBlockState(state);
            if (tankInventory != null && state.hasProperty(COUNT)) {
                tankInventory.setCapacity(volume());
            }
        }

        @Override
        protected SmartFluidTank createInventory() {
            return new SmartFluidTank(volume(), this::onFluidStackChanged) {
                @Override
                public int fill(FluidStack fluid, FluidAction action) {
                    return getFluidAmount() >= getCapacity() ? 0 : super.fill(fluid, action);
                }

                // Create recomputes capacity from multiblock dimensions on NBT load.
                @Override
                public FluidTank setCapacity(int ignored) {
                    return super.setCapacity(volume());
                }
            };
        }

        @Override
        protected void updateConnectivity() {}

        @Override
        protected void onFluidStackChanged(FluidStack fluid) {
            if (level != null && !level.isClientSide) {
                setChanged();
                sendData();
            }
        }
    }
}
