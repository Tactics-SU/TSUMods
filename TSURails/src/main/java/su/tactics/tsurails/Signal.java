package su.tactics.tsurails;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import static su.tactics.tsurails.Route.Heading;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** A signal rail is a one-way section boundary, not a redstone-controlled global switch. */
public class Signal extends OneWay.Plain {
    static final BooleanProperty GREEN=BlockStateProperties.LIT;
    final boolean chain, boosted;
    Signal(Properties p,boolean chain){this(p,chain,false);}
    private Signal(Properties p,boolean chain,boolean boosted){super(p);this.chain=chain;this.boosted=boosted;registerDefaultState(defaultBlockState().setValue(GREEN,false));}

    static final class Boost extends Signal {
        Boost(Properties props, boolean chain) {
            super(props,chain,true);
            registerDefaultState(defaultBlockState().setValue(RailPower.POWERED,false));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
            super.createBlockStateDefinition(builder);
            builder.add(RailPower.POWERED);
        }
        @Override protected void updateState(BlockState state, Level level, BlockPos pos, Block neighbor) {
            super.updateState(state,level,pos,neighbor);
            if (level instanceof ServerLevel server) RailPower.sync(server,pos);
        }
        @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
            super.onPlace(state,level,pos,old,moved);
            if (!old.is(this) && level instanceof ServerLevel server) RailPower.sync(server,pos);
        }
    }

    @Override public void onMinecartPass(BlockState state, Level level, BlockPos pos, AbstractMinecart cart) {
        if(boosted && level instanceof ServerLevel server && Interlocking.holdsGate(server,cart,pos)){
            var dir=Heading.valueOf(state.getValue(ARROW).name());
            RailThrust.pass(server,pos,cart,RailThrust.tangent(dir,dir));
        }
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState>b){super.createBlockStateDefinition(b);b.add(GREEN);}
    @Override protected void tick(BlockState state,net.minecraft.server.level.ServerLevel level,net.minecraft.core.BlockPos pos,net.minecraft.util.RandomSource random){
        if(state.getValue(GREEN))level.setBlock(pos,state.setValue(GREEN,false),2);
    }
}
