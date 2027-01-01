package su.tactics.tsurails;

import java.util.EnumSet;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import static su.tactics.tsurails.Route.Heading;

/** A level intersection. No world-wide switch state: the cart owns its choice. */
public class RouteRail extends RailBlock {
    private record Choice(BlockPos pos, long tick, RailShape shape) {}
    // A boarding cart starts on the outgoing axis, with no physical rail behind it.
    private record Travel(BlockPos pos, long tick, Heading in, Heading out, boolean boarding) {}
    private final Map<AbstractMinecart,Choice> choices = java.util.Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<AbstractMinecart,Travel> travel = java.util.Collections.synchronizedMap(new WeakHashMap<>());
    final boolean boosted;
    public RouteRail(Properties props) { this(props,false); }
    private RouteRail(Properties props, boolean boosted) { super(props); this.boosted=boosted; }

    static final class Boost extends RouteRail {
        Boost(Properties props) {
            super(props,true);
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

    @Override public boolean isFlexibleRail(BlockState state,BlockGetter world,BlockPos pos){return false;}
    static Direction dir(Heading h){return Direction.valueOf(h.name());}
    static Heading heading(double x,double z){return Math.abs(x)>Math.abs(z)?(x<0?Heading.WEST:Heading.EAST):(z<0?Heading.NORTH:Heading.SOUTH);}
    static int input(AbstractMinecart cart){return cart.getFirstPassenger() instanceof Player p ? (p.xxa < -.01 ? 1 : p.xxa > .01 ? -1 : 0) : 0;}
    private static Path colonyPath(AbstractMinecart cart) {
        if (!(cart.getFirstPassenger() instanceof Mob mob) || !mob.getType().builtInRegistryHolder().key().location().getNamespace().equals("minecolonies")) return null;
        Path path=mob.getNavigation().getPath();
        return path==null || path.isDone() ? null : path;
    }
    private static Heading nextDirection(Path path,int i) {
        var a=path.getNode(i);
        for(int j=i+1;j<path.getNodeCount();j++){
            var b=path.getNode(j);int dx=b.x-a.x,dz=b.z-a.z;
            if(dx==0&&dz==0)continue;
            return Math.abs(dx)+Math.abs(dz)==1 ? heading(dx,dz):null;
        }
        return null;
    }
    static Heading pathExit(AbstractMinecart cart,BlockPos pos,boolean ahead){
        Path path=colonyPath(cart); if(path==null)return null;
        int index=path.getNextNodeIndex();
        for(int i=Math.max(0,index-2);i<Math.min(index+(ahead?160:3),path.getNodeCount()-1);i++){
            var a=path.getNode(i); if(a.x!=pos.getX()||a.z!=pos.getZ()||Math.abs(a.y-pos.getY())>1)continue;
            return nextDirection(path,i);
        }return null;
    }
    static RailShape shape(Heading in,Heading out){
        Heading from=in.turn(2);
        if(in==out||from==out)return in==Heading.WEST||in==Heading.EAST?RailShape.EAST_WEST:RailShape.NORTH_SOUTH;
        var pair=EnumSet.of(from,out);
        if(pair.contains(Heading.NORTH))return pair.contains(Heading.EAST)?RailShape.NORTH_EAST:RailShape.NORTH_WEST;
        return pair.contains(Heading.EAST)?RailShape.SOUTH_EAST:RailShape.SOUTH_WEST;
    }
    static Heading choose(BlockGetter world,BlockPos pos,AbstractMinecart cart,Heading in){
        var exits=EnumSet.noneOf(Heading.class);
        for(Heading h:Heading.values()){
            var q=pos.relative(dir(h));var s=world.getBlockState(q);
            if(!(s.getBlock() instanceof BaseRailBlock rail)||!OneWay.allows(s,dir(h)))continue;
            if(rail instanceof RouteRail || connects(rail.getRailDirection(s,world,q,null),h.turn(2)))exits.add(h);
        }
        Heading planned=world instanceof net.minecraft.server.level.ServerLevel server ? Interlocking.reserved(server,cart,pos) : null;
        return Route.exit(in,exits,input(cart),planned!=null?planned:pathExit(cart,pos,false));
    }
    private static boolean connects(RailShape shape,Heading port){return switch(shape){
        case NORTH_SOUTH,ASCENDING_NORTH,ASCENDING_SOUTH -> port==Heading.NORTH||port==Heading.SOUTH;
        case EAST_WEST,ASCENDING_EAST,ASCENDING_WEST -> port==Heading.EAST||port==Heading.WEST;
        case NORTH_EAST -> port==Heading.NORTH||port==Heading.EAST;case NORTH_WEST -> port==Heading.NORTH||port==Heading.WEST;
        case SOUTH_EAST -> port==Heading.SOUTH||port==Heading.EAST;case SOUTH_WEST -> port==Heading.SOUTH||port==Heading.WEST;};}
    static boolean canApproach(BlockGetter world, BlockPos pos, AbstractMinecart cart, Heading in) {
        var block=world.getBlockState(pos).getBlock();
        Heading out=choose(world,pos,cart,in);
        if (out==null) return false;
        return !(block instanceof RouteRail rail) || !rail.boosted || (approach(world,pos,in)
            && port(world,pos.relative(dir(out)),out.turn(2),out));
    }

    private static boolean approach(BlockGetter world, BlockPos pos, Heading in) {
        return port(world,pos.relative(dir(in.turn(2))),in,in);
    }

    private static boolean port(BlockGetter world, BlockPos pos, Heading side, Heading direction) {
        var state=world.getBlockState(pos);
        if (!(state.getBlock() instanceof BaseRailBlock rail) || !OneWay.allows(state,dir(direction))) return false;
        if (rail instanceof RouteRail) return true;
        var shape=rail.getRailDirection(state,world,pos,null);
        return !shape.isAscending() && connects(shape,side);
    }

    // Only loaded for a MineColonies passenger. Do not treat a stopped through-cart
    // or a future visit to this junction as a new boarding.
    private static volatile boolean boardingUnavailable;
    private static int boardingIndex(AbstractMinecart cart, Path path, BlockPos pos) {
        if (path == null || boardingUnavailable) return -1;
        try {
            return ColonyEntry.index(cart, path, pos);
        } catch (LinkageError incompatible) {
            boardingUnavailable = true;
            System.getLogger("tsurails").log(System.Logger.Level.WARNING,
                "MineColonies boarding support disabled: incompatible path API", incompatible);
            return -1;
        }
    }
    private static final class ColonyEntry {
        static int index(AbstractMinecart cart, Path path, BlockPos pos) {
            if (!(cart instanceof com.minecolonies.api.entity.other.MinecoloniesMinecart)) return -1;
            // followThePath can already have advanced past the spawn point this tick.
            int next=path.getNextNodeIndex();
            for(int i=next;i>=Math.max(0,next-2);i--) {
                var node=path.getNode(i);
                if (node.x!=pos.getX() || node.z!=pos.getZ() || Math.abs(node.y-pos.getY())>1) {
                    if (i<next) break;
                    continue;
                }
                if (node instanceof com.minecolonies.core.entity.pathfinding.PathPointExtended point
                        && point.isOnRails() && point.isRailsEntry()) return i;
            }
            return -1;
        }
    }

    private Travel committed(Level level, BlockPos pos, AbstractMinecart cart) {
        long now=level.getGameTime();
        Travel old=travel.get(cart);
        if (old!=null && old.pos.equals(pos) && now-old.tick<=2) {
            var reserved=level instanceof ServerLevel server ? Interlocking.reserved(server,cart,pos) : null;
            if ((reserved!=null && reserved!=old.out) || (!old.boarding && !approach(level,pos,old.in))
                || !port(level,pos.relative(dir(old.out)),old.out.turn(2),old.out)) return null;
            var choice=new Travel(old.pos,now,old.in,old.out,old.boarding);
            travel.put(cart,choice);
            return choice;
        }
        Vec3 v=cart.getDeltaMovement();
        if (level instanceof ServerLevel server && Math.abs(cart.getX()-pos.getX()-.5)<1.e-6
                && Math.abs(cart.getZ()-pos.getZ()-.5)<1.e-6) {
            Path path=colonyPath(cart);
            int entry=boardingIndex(cart,path,pos);
            if (entry>=0) {
                // MineColonies' first push points OUT, not in from the opposite rail.
                Heading out=nextDirection(path,entry);
                Heading reserved=Interlocking.reserved(server,cart,pos);
                if (out==null || (reserved!=null && reserved!=out)
                        || !port(level,pos.relative(dir(out)),out.turn(2),out)
                        || Interlocking.reservedByOther(server,cart,pos)) return null;
                var choice=new Travel(pos.immutable(),now,out,out,true);
                travel.put(cart,choice);
                return choice;
            }
        }
        if(v.horizontalDistanceSqr()<1.e-6) {
            double dx=pos.getX()+.5-cart.getX(),dz=pos.getZ()+.5-cart.getZ();
            // No invented direction for a centred cart or for one on a curve with no remembered entry.
            if (Math.max(Math.abs(dx),Math.abs(dz))<.05 || Math.min(Math.abs(dx),Math.abs(dz))>.05) return null;
            v=new Vec3(dx,0,dz);
        }
        Heading in=heading(v.x,v.z);
        if (!approach(level,pos,in)) return null;
        Heading out=choose(level,pos,cart,in);
        if (out==null || !port(level,pos.relative(dir(out)),out.turn(2),out)) return null;
        var choice=new Travel(pos.immutable(),now,in,out,false);
        travel.put(cart,choice);
        return choice;
    }

    boolean prepareBoost(ServerLevel level, BlockPos pos, AbstractMinecart cart) {
        Travel choice=committed(level,pos,cart);
        if (choice==null) return false;
        var forward=RailThrust.tangent(choice.in,choice.out);
        // Do not let a collision send the cart backwards through its entry on the committed curve.
        if(cart.getDeltaMovement().dot(forward)<-1.e-6) return false;
        RailThrust.start(level,pos,cart,forward);
        return true;
    }

    @Override public void onMinecartPass(BlockState state, Level level, BlockPos pos, AbstractMinecart cart) {
        if (!boosted || !(level instanceof ServerLevel server)) return;
        Travel choice=travel.get(cart);
        if(choice!=null && choice.pos.equals(pos) && choice.tick==level.getGameTime())
            RailThrust.pass(server,pos,cart,RailThrust.tangent(choice.in,choice.out));
    }

    @Override public RailShape getRailDirection(BlockState state,BlockGetter world,BlockPos pos,AbstractMinecart cart){
        if(cart==null || !(world instanceof Level level))return state.getValue(SHAPE);
        if(boosted){
            Travel choice=committed(level,pos,cart);
            return choice==null?state.getValue(SHAPE):shape(choice.in,choice.out);
        }
        long now=level.getGameTime(); Choice old=choices.get(cart);
        if(old!=null && old.pos.equals(pos)&&now-old.tick<=2){choices.put(cart,new Choice(old.pos,now,old.shape));return old.shape;}
        Vec3 v=cart.getDeltaMovement(); Heading in=heading(v.x,v.z);
        if(v.horizontalDistanceSqr()<1.e-6){double dx=pos.getX()+.5-cart.getX(),dz=pos.getZ()+.5-cart.getZ(); if(Math.max(Math.abs(dx),Math.abs(dz))<.05)return state.getValue(SHAPE);in=heading(dx,dz);}
        Heading out=choose(world,pos,cart,in); RailShape result=shape(in,out==null?in:out);
        choices.put(cart,new Choice(pos.immutable(),now,result));return result;
    }
}
