package su.tactics.engineering;

import com.simibubi.create.content.kinetics.base.*;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.AttachFace;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.ATTACH_FACE;
import su.tactics.engineering.api.ModuleSnapshot;
import su.tactics.engineering.api.WorkResult.State;

final class Drive extends KineticBlockEntity {
    static final class Face extends KineticBlock implements IBE<Drive> {
        Face() {
            super(Properties.of().strength(3));
            registerDefaultState(defaultBlockState().setValue(ATTACH_FACE,AttachFace.WALL));
        }
        @Override protected net.minecraft.world.InteractionResult useWithoutItem(BlockState s,net.minecraft.world.level.Level level,BlockPos pos,net.minecraft.world.entity.player.Player p,net.minecraft.world.phys.BlockHitResult hit) {
            if(!level.isClientSide && level.getBlockEntity(pos) instanceof Drive drive)
                p.openMenu(new net.minecraft.world.SimpleMenuProvider((id,inv,user)->new PanelMenu(id,inv,drive,true),getName()));
            return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
        }
        public Class<Drive> getBlockEntityClass() { return Drive.class; }
        public BlockEntityType<Drive> getBlockEntityType() { return Parts.DRIVE_TYPE.get(); }
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) {
            b.add(HORIZONTAL_FACING,ATTACH_FACE);
        }
        public BlockState getStateForPlacement(BlockPlaceContext c) {
            var look=c.getNearestLookingDirection();
            return oriented(defaultBlockState(),c.isSecondaryUseActive()?look:look.getOpposite());
        }
        public Direction.Axis getRotationAxis(BlockState s) { return direction(s).getAxis(); }
        public boolean hasShaftTowards(LevelReader w, BlockPos p, BlockState s, Direction d) {
            return direction(s) == d;
        }
    }

    // Old states and callers setting HORIZONTAL_FACING retain wall semantics.
    static BlockState oriented(BlockState base, Direction out) {
        return switch(out) {
            case UP -> base.setValue(ATTACH_FACE,AttachFace.FLOOR);
            case DOWN -> base.setValue(ATTACH_FACE,AttachFace.CEILING);
            default -> base.setValue(ATTACH_FACE,AttachFace.WALL).setValue(HORIZONTAL_FACING,out);
        };
    }

    static Direction direction(BlockState s) {
        return switch(s.getValue(ATTACH_FACE)) {
            case FLOOR -> Direction.UP;
            case CEILING -> Direction.DOWN;
            case WALL -> s.getValue(HORIZONTAL_FACING);
        };
    }

    private float impact;
    private int phase;
    private BlockPos phaseOwner;
    private ModuleSnapshot phaseModules;
    private int phaseDivisor;
    boolean advance(BlockPos owner,ModuleSnapshot modules,int divisor) {
        // A cheap first tick must not pay half of an upgraded machine's pulse.
        if(!owner.equals(phaseOwner) || !modules.equals(phaseModules) || divisor!=phaseDivisor){
            phase=0;
            phaseOwner=owner.immutable();
            phaseModules=modules;
            phaseDivisor=divisor;
        }
        if(++phase<divisor)return false;
        phase=0;
        return true;
    }
    // Only read the last network publication. In particular, never create or update
    // a kinetic network in a tooltip request. Stress includes this drive even on stall.
    record Reading(State state,float rpm,float requested,float actual,float available) {}
    Reading snapshot(float min) {
        boolean connected=hasNetwork() && hasSource();
        boolean unavailable=connected && !level.hasChunkAt(source);
        float rpm=connected && !unavailable ? Math.abs(getSpeed()) : 0;
        float request=connected ? Math.abs(getTheoreticalSpeed())*impact : 0;
        float actual=rpm*impact;
        float available=connected ? Math.max(0,capacity-Math.max(0,stress-request)) : 0;
        if(unavailable || (connected && networkDirty) || !Float.isFinite(rpm) || !Float.isFinite(request)
                || !Float.isFinite(available) || !Float.isFinite(actual))
            return new Reading(State.UNLOADED,0,0,0,0);
        State state=impact==0 ? State.IDLE : !connected ? State.STOPPED :
                isOverStressed() ? State.OVERLOADED : rpm==0 ? State.STOPPED :
                rpm<min ? State.TOO_SLOW : State.RUNNING;
        return new Reading(state,rpm,request,actual,available);
    }

    int reading(int channel) {
        float speed=Math.abs(getSpeed());
        return switch(channel) {
            case 0 -> Math.round(speed*10);
            case 1 -> Math.round(speed*impact*10);
            case 2 -> Math.round(Math.abs(getTheoreticalSpeed())*impact*10);
            default -> isOverStressed()?2:impact>0?1:0;
        };
    }
    private long requested = Long.MIN_VALUE;
    private long served = Long.MIN_VALUE;
    Drive(BlockPos p, BlockState s) { super(Parts.DRIVE_TYPE.get(),p,s); }

    @Override public float calculateStressApplied() { return lastStressApplied = impact; }

    private void load(float value) {
        if (impact == value) return;
        impact = value;
        if (hasNetwork() && getOrCreateNetwork().members.containsKey(this))
            getOrCreateNetwork().updateStressFor(this,calculateStressApplied());
    }

    @Override public void initialize() {
        super.initialize();
        // addSilently subtracts the old contribution but does not publish the new total.
        if (!level.isClientSide && hasNetwork()) getOrCreateNetwork().updateStress();
    }

    @Override public void tick() {
        super.tick();
        if (!level.isClientSide && requested < level.getGameTime()-1) load(0);
    }

    State request(long now, boolean demand, float min, float cost) {
        if (served == now) return State.ALREADY_TICKED;
        served = now;
        requested = now;
        load(demand ? cost : 0);
        if (!demand) return State.IDLE;
        if (!hasNetwork() || !hasSource() || !getOrCreateNetwork().members.containsKey(this))
            return State.STOPPED;
        if (!level.hasChunkAt(source)) return State.UNLOADED;
        if (networkDirty) getOrCreateNetwork().updateNetwork();
        if (isOverStressed()) return State.OVERLOADED;
        float rpm = Math.abs(getSpeed());
        if (!Float.isFinite(rpm) || rpm == 0) return State.STOPPED;
        return rpm < min ? State.TOO_SLOW : State.RUNNING;
    }
}
