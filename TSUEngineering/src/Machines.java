package su.tactics.engineering;

import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import su.tactics.multiblocks.api.Inspection;
import su.tactics.engineering.api.*;
import su.tactics.engineering.api.WorkResult.State;

public final class Machines {
    private Machines() {}
    public static su.tactics.multiblocks.api.Blueprint centerBlueprint(net.minecraft.resources.ResourceLocation id,
            net.minecraft.world.level.block.Block terminal,CenterLayout layout){
        return CenterPattern.create(id,terminal,layout);
    }
    record Assembly(State fault, java.util.List<Port> ports, BlockEntity drive, BlockPos data, BlockPos problem,
                    ModuleSnapshot modules, FixedLayout layout) {
        Assembly(State fault,BlockPos problem) {
            this(fault,problem,new ModuleSnapshot(switch(fault){
                case UNLOADED -> ModuleSnapshot.State.UNLOADED;
                case MISSING_MODULE -> ModuleSnapshot.State.MISSING;
                case OBSTRUCTED -> ModuleSnapshot.State.OBSTRUCTED;
                default -> ModuleSnapshot.State.INCOMPLETE;
            },null,0,problem));
        }
        Assembly(State fault,BlockPos problem,ModuleSnapshot modules) {
            this(fault,java.util.List.of(),null,null,problem,modules,null);
        }
    }

    private static State reason(Inspection.Issue issue) {
        return switch(issue.error()) {
            case UNAVAILABLE -> State.UNLOADED;
            case TOO_FEW -> "drive".equals(issue.role()) ? State.MISSING_DRIVE : State.MISSING_PORT;
            case TOO_MANY -> "port".equals(issue.role()) ? State.EXTRA_PORT : State.INCOMPLETE;
            case OBSTRUCTED -> State.OBSTRUCTED;
            case RULE -> "machine.tsuengineering.one_drive".equals(issue.role()) ? State.MISSING_DRIVE : State.INCOMPLETE;
            case WRONG_PART -> switch(issue.key()) {
                case "drive" -> State.MISSING_DRIVE;
                case "module" -> State.MISSING_MODULE;
                default -> State.INCOMPLETE;
            };
            default -> State.INCOMPLETE;
        };
    }

    static Assembly inspect(BlockEntity be) {
        var anchor=be.getBlockPos();
        if (be.isRemoved() || !(be.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return new Assembly(State.UNLOADED,anchor);
        var spec=((MachineController)be).layout();
        var def=FixedPattern.forInspection(be.getBlockState().getBlock(),spec);
        var result=Inspection.inspect(level,def.plan(),anchor,spec.front(),Inspection.Availability.TICKING,false);
        if(result.status()==Inspection.Status.UNLOADED)
            return new Assembly(State.UNLOADED,result.issues().getFirst().pos());
        ModuleSnapshot modules=null;
        if(def.group()!=null){
            modules=def.group().read(result);
            if(modules.state()!=ModuleSnapshot.State.READY){
                var fault=switch(modules.state()){
                    case MISSING -> State.MISSING_MODULE;
                    case OBSTRUCTED -> State.OBSTRUCTED;
                    default -> State.INCOMPLETE;
                };
                return new Assembly(fault,modules.problem(),modules);
            }
        }
        if(result.status()!=Inspection.Status.VALID) {
            var issue=result.issues().getFirst();
            if("machine.tsuengineering.one_drive".equals(issue.role()) &&
                    result.positions("drive").size()+result.positions("electric").size()>1)
                return new Assembly(State.INCOMPLETE,null);
            return new Assembly(reason(issue),issue.pos());
        }
        // TSUMultiblocks checks states, not the live instance behind each position.
        if(level.getBlockEntity(anchor)!=be)return new Assembly(State.INCOMPLETE,anchor);
        var shafts=result.positions("drive");
        var motors=result.positions("electric");
        if(shafts.size()+motors.size()!=1)return new Assembly(State.MISSING_DRIVE,null);
        var pos=(shafts.isEmpty()?motors:shafts).getFirst();
        var drive=level.getBlockEntity(pos);
        if(!(shafts.isEmpty()?drive instanceof ElectricDrive:drive instanceof Drive) || drive.isRemoved())
            return new Assembly(State.MISSING_DRIVE,pos);
        var ports=new java.util.ArrayList<Port>(spec.maxInputs());
        for(var p:result.positions("port")) {
            if(!(level.getBlockEntity(p) instanceof Port port) || port.isRemoved())
                return new Assembly(State.INCOMPLETE,p);
            ports.add(port);
        }
        var data=result.positions("data");
        if(modules==null)modules=spec.module()==null
            ? new ModuleSnapshot(ModuleSnapshot.State.NONE,null,0,null)
            : new ModuleSnapshot(ModuleSnapshot.State.READY,spec.module(),1,null);
        return new Assembly(null,ports,drive,data.isEmpty()?null:data.getFirst(),null,modules,spec);
    }

    // Legacy is directly below. For a central roof socket the front is 1..3
    // blocks away, with at most one block of lateral offset on either side.
    private static final java.util.Set<BlockPos> OFFSETS=offsets();
    static java.util.Set<BlockPos> offsets() {
        var offsets=new java.util.LinkedHashSet<BlockPos>();
        offsets.add(BlockPos.ZERO.below(3));
        for(var front:Direction.Plane.HORIZONTAL)
            for(int drop=1;drop<=2;drop++) for(int depth=1;depth<=3;depth++) for(int side=-1;side<=1;side++)
                offsets.add(BlockPos.ZERO.below(drop).relative(front,depth).relative(front.getClockWise(),side));
        return java.util.Set.copyOf(offsets);
    }

    private record Owner(BlockPos anchor,boolean unknown) {}
    private static Owner owner(ServerLevel level,BlockPos port,BlockPos validated) {
        BlockPos found=validated;
        boolean unknown=false;
        for(var delta:OFFSETS) {
            var pos=port.offset(delta);
            if(pos.equals(validated))continue;
            var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            if(chunk==null){unknown=true;continue;}
            if(!chunk.getBlockState(pos).hasBlockEntity())continue;
            var be=chunk.getBlockEntity(pos);
            if(be instanceof NetworkController terminal){
                var layout=terminal.centerLayout();
                var plan=CenterPattern.lookup(be,layout);
                if(plan==null || plan.cells().stream().noneMatch(c -> c.option("data")!=null &&
                        plan.world(pos,layout.front(),c).equals(port)))continue;
                var other=Center.inspect(be);
                if(other.state()==PowerSnapshot.State.UNAVAILABLE)unknown=true;
                if(!port.equals(other.data()))continue;
            }else if(be instanceof MachineController machine){
                var layout=machine.layout();
                if(layout.module()==null)continue;
                var plan=FixedPattern.forInspection(be.getBlockState().getBlock(),layout).plan();
                if(plan.cells().stream().noneMatch(c -> c.option("data")!=null &&
                        plan.world(pos,layout.front(),c).equals(port)))continue;
                var other=inspect(be);
                if(other.fault()==State.UNLOADED)unknown=true;
                if(!port.equals(other.data()))continue;
            }else continue;
            if(found!=null)return new Owner(null,true);
            found=pos;
        }
        // A complete shell rules out a second displaced shell through its walls/interior.
        return new Owner(found,found==null && unknown);
    }

    private static final java.util.Map<ServerLevel,Payments> payments=new java.util.WeakHashMap<>();

    public static PowerSnapshot power(BlockEntity terminal){
        var center=Center.inspect(terminal);
        var input=center.input();
        if(input==null)return new PowerSnapshot(center.state(),null,0,0);
        var level=(ServerLevel)terminal.getLevel();
        var ledger=payments.get(level);
        if(ledger!=null && ledger.conflict(level.getGameTime(),terminal.getBlockPos(),terminal,input.getBlockPos(),input))
            return new PowerSnapshot(PowerSnapshot.State.CONFLICT,null,0,0);
        return new PowerSnapshot(center.state(),input.getBlockPos(),input.energy,input.capacity());
    }

    public static PowerPayment pay(BlockEntity terminal,int amountFE){
        if(amountFE<=0)throw new IllegalArgumentException("Positive FE required");
        var center=Center.inspect(terminal);
        if(center.state()!=PowerSnapshot.State.READY)return switch(center.state()){
            case UNAVAILABLE -> PowerPayment.UNAVAILABLE;
            case CONFLICT -> PowerPayment.CONFLICT;
            default -> PowerPayment.INVALID;
        };
        var level=(ServerLevel)terminal.getLevel();
        var input=center.input();
        return payments.computeIfAbsent(level,k->new Payments()).charge(level.getGameTime(),
            terminal.getBlockPos(),terminal,input.getBlockPos(),input,amountFE,input.energy,remaining->{
                input.energy=remaining;
                input.setChanged();
            });
    }

    public static DataNetwork network(BlockEntity controller){
        BlockPos port;
        if(controller instanceof NetworkController){
            var center=Center.inspect(controller);
            if(center.state()!=PowerSnapshot.State.READY)
                return new DataNetwork(center.state()==PowerSnapshot.State.UNAVAILABLE?
                    DataNetwork.State.UNAVAILABLE:DataNetwork.State.INVALID,java.util.List.of());
            port=center.data();
        }else if(controller instanceof MachineController){
            var source=inspect(controller);
            if(source.fault()!=null)return new DataNetwork(source.fault()==State.UNLOADED ?
                DataNetwork.State.UNAVAILABLE : DataNetwork.State.INVALID,java.util.List.of());
            port=source.data();
        }else return new DataNetwork(DataNetwork.State.INVALID,java.util.List.of());
        var l=(ServerLevel)controller.getLevel();
        if(port==null)
            return new DataNetwork(DataNetwork.State.NO_PORT,java.util.List.of());
        if(Span.socket(l,port)==null)return new DataNetwork(DataNetwork.State.INVALID,java.util.List.of());
        var self=owner(l,port,controller.getBlockPos());
        if(!controller.getBlockPos().equals(self.anchor()))
            return new DataNetwork(self.unknown()?DataNetwork.State.UNAVAILABLE:DataNetwork.State.INVALID,java.util.List.of());
        var route=Wires.of(l).trace(l,port);
        if(route.limit())return new DataNetwork(DataNetwork.State.LIMIT,java.util.List.of());
        var peers=new java.util.ArrayList<BlockPos>();
        boolean incomplete=route.incomplete();
        for(var p:route.nodes()){
            if(p.equals(port)||!l.getBlockState(p).is(Parts.DATA.get()))continue;
            var other=owner(l,p,null);
            incomplete|=other.unknown();
            if(other.anchor()!=null)peers.add(other.anchor());
        }
        return new DataNetwork(incomplete?DataNetwork.State.PARTIAL:DataNetwork.State.ONLINE,peers);
    }

    public static <T extends BlockEntity & MachineController> net.minecraft.world.Container input(T controller) {
        var a=inspect(controller);
        net.minecraft.world.Container combined=null;
        for(var port:a.ports()) {
            if(!port.bind(controller))return null;
            combined=combined==null ? port : new net.minecraft.world.CompoundContainer(combined,port);
        }
        return combined;
    }

    public static <T extends BlockEntity & MachineController> ModuleSnapshot modules(T controller) {
        return inspect(controller).modules();
    }

    public static <T extends BlockEntity & MachineController> ModuleOperation operate(T controller,boolean demand) {
        var a=inspect(controller);
        return new ModuleOperation(run(controller,demand,a),a.modules());
    }

    public static <T extends BlockEntity & MachineController> WorkResult run(T controller, boolean demand) {
        return run(controller,demand,inspect(controller));
    }

    private static <T extends BlockEntity & MachineController> WorkResult run(T controller,boolean demand,Assembly a) {
        if (a.fault()!=null) return new WorkResult(a.fault(),0,0,a.problem());
        for(var port:a.ports()) if(!port.bind(controller)) return new WorkResult(State.BUSY,0,0,port.getBlockPos());
        var spec=a.layout();
        long now=controller.getLevel().getGameTime();
        if(a.drive() instanceof ElectricDrive electric)
            return electric.request(now,controller.getBlockPos(),a.modules(),spec.ticksPerWork(),demand);
        var shaft=(Drive)a.drive();
        float cost=spec.impact()*Math.max(1,a.modules().count());
        if(!Float.isFinite(cost))return new WorkResult(State.INCOMPLETE,0);
        var state=shaft.request(now,demand,spec.minRpm(),cost);
        float rpm = Math.abs(shaft.getSpeed());
        BlockPos problem = switch(state) {
            case STOPPED, TOO_SLOW, OVERLOADED -> a.drive().getBlockPos();
            case UNLOADED -> shaft.source;
            default -> null;
        };
        boolean paid=state==State.RUNNING && shaft.advance(controller.getBlockPos(),a.modules(),spec.ticksPerWork());
        return new WorkResult(state,paid?1:0,Float.isFinite(rpm)?rpm:0,problem);
    }
}
