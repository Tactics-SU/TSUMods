package su.tactics.engineering;

import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.*;
import net.neoforged.neoforge.common.ModConfigSpec;
import su.tactics.engineering.api.*;
import static su.tactics.engineering.api.WorkResult.State.*;

/** A local energy sink, not a generator or a bridge to the kinetic network. */
final class ElectricDrive extends EnergyBuffer {
    private static final ModConfigSpec.Builder CONFIG=new ModConfigSpec.Builder();
    private static final ModConfigSpec.IntValue COST=CONFIG.comment("FE per active tick per installed module.")
        .defineInRange("electric.fePerModuleTick",32,1,Integer.MAX_VALUE/8);
    private static final ModConfigSpec.IntValue CAP=CONFIG.comment("Local FE buffer. Excess after downsizing is drained by work.")
        .defineInRange("electric.capacityFE",25600,1,Integer.MAX_VALUE);
    private static final ModConfigSpec.IntValue PERIOD=CONFIG.comment("Paid ticks per work pulse; 0 follows the controller.")
        .defineInRange("electric.ticksPerWork",0,0,12000);
    static final ModConfigSpec.IntValue INPUT_CAP=CONFIG.comment("FE capacity of each standalone energy input.")
        .defineInRange("energyInput.capacityFE",800,1,Integer.MAX_VALUE);
    static final ModConfigSpec SPEC=CONFIG.build();

    static final class Face extends EnergyBuffer.Face {
        public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new ElectricDrive(pos,state);}
    }

    private int phase,price,period;
    private BlockPos owner;
    private ModuleSnapshot modules;
    private long served=Long.MIN_VALUE;
    private boolean demand,paid;
    ElectricDrive(BlockPos pos,BlockState state){super(Parts.ELECTRIC_TYPE.get(),pos,state);}

    @Override int capacity(){return CAP.getAsInt();}

    WorkResult request(long now,BlockPos anchor,ModuleSnapshot installed,int defaultPeriod,boolean active){
        if(served==now)return new WorkResult(ALREADY_TICKED,0);
        served=now;
        demand=active;
        paid=false;
        int cost=COST.getAsInt()*installed.count();
        int divisor=PERIOD.getAsInt();
        if(divisor==0)divisor=defaultPeriod;
        if(!anchor.equals(owner) || !installed.equals(modules) || price!=cost || period!=divisor){
            owner=anchor.immutable();modules=installed;price=cost;period=divisor;phase=0;
        }
        if(!active)return new WorkResult(IDLE,0);
        if(energy<price)return new WorkResult(STOPPED,0,0,worldPosition);
        energy-=price;
        setChanged();
        paid=true;
        if(++phase<period)return new WorkResult(RUNNING,0);
        phase=0;
        return new WorkResult(RUNNING,1);
    }

    String describe(CompoundTag tag,BlockPos anchor,ModuleSnapshot installed){
        boolean recent=demand && served>=level.getGameTime()-1 && anchor.equals(owner) && installed.equals(modules);
        tag.putInt("fe",energy);
        tag.putInt("capacity",CAP.getAsInt());
        tag.putInt("requested",recent?price:0);
        tag.putInt("actual",recent && paid?price:0);
        if(!recent)return "idle";
        if(paid)return "running";
        return price>CAP.getAsInt()?"small_buffer":"no_energy";
    }

}
