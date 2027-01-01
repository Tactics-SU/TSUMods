package su.tactics.engineering;

import java.util.List;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.storage.loot.LootParams;
import net.neoforged.neoforge.energy.IEnergyStorage;
import su.tactics.engineering.api.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;


/** Shared local charge only; consumers own the rules for spending it. */
abstract class EnergyBuffer extends BlockEntity implements Portable {
    int energy;
    abstract int capacity();
    EnergyBuffer(net.minecraft.world.level.block.entity.BlockEntityType<?> type,BlockPos pos,BlockState state){
        super(type,pos,state);
    }

    static abstract class Face extends Block implements EntityBlock {
        Face(){super(Properties.of().strength(3));registerDefaultState(defaultBlockState().setValue(FACING,Direction.NORTH));}
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(FACING);}
        public BlockState getStateForPlacement(BlockPlaceContext c){
            var look=c.getNearestLookingDirection();
            return defaultBlockState().setValue(FACING,c.isSecondaryUseActive()?look:look.getOpposite());
        }
        @Override protected List<ItemStack> getDrops(BlockState state,LootParams.Builder ctx){return Portable.drops(super.getDrops(state,ctx),ctx);}
        @Override public BlockState playerWillDestroy(Level l,BlockPos p,BlockState s,Player player){
            Portable.creative(l,p,player);
            return super.playerWillDestroy(l,p,s,player);
        }
        @Override public void setPlacedBy(Level l,BlockPos p,BlockState s,LivingEntity placer,ItemStack stack){
            if(l instanceof ServerLevel && l.getBlockEntity(p) instanceof EnergyBuffer drive)
                drive.restoreLocal(Portable.local(stack),l.registryAccess());
        }
    }

    private final IEnergyStorage input=new IEnergyStorage(){
        public boolean canReceive(){return !isRemoved();}
        public boolean canExtract(){return false;}
        public int extractEnergy(int amount,boolean simulate){return 0;}
        public int getEnergyStored(){return energy;}
        public int getMaxEnergyStored(){return Math.max(energy,capacity());}
        public int receiveEnergy(int amount,boolean simulate){
            if(amount<=0 || isRemoved() || !(level instanceof ServerLevel l) || !l.getServer().isSameThread())return 0;
            int accepted=Math.min(amount,Math.max(0,capacity()-energy));
            if(!simulate && accepted>0){energy+=accepted;setChanged();}
            return accepted;
        }
    };
    IEnergyStorage input(Direction side){return side==getBlockState().getValue(FACING)?input:null;}

    // Persist only the charge. Never carry work, demand or the controller to another location.
    public CompoundTag packLocal(HolderLookup.Provider access){
        var tag=new CompoundTag();
        if(energy>0)tag.putInt("fe",energy);
        return tag;
    }
    public void restoreLocal(CompoundTag tag,HolderLookup.Provider access){energy=Math.max(0,tag.getInt("fe"));setChanged();}
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider access){
        super.saveAdditional(tag,access);tag.putInt("fe",energy);
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider access){
        super.loadAdditional(tag,access);energy=Math.max(0,tag.getInt("fe"));
    }
}
