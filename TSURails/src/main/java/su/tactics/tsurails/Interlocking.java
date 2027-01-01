package su.tactics.tsurails;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static su.tactics.tsurails.Route.Heading;

/** Server thread only. Restrict signalling to connected, flat, entity-loaded sections; fail closed otherwise. */
final class Interlocking {
    private static final int LIMIT=160;
    record Lease(BlockPos gate,Set<BlockPos> cells,Map<BlockPos,Heading> turns) {}
    private static final Map<ServerLevel,Map<UUID,Lease>> LOCKS=new WeakHashMap<>();
    private static final Map<AbstractMinecart,Long> WAIT=new WeakHashMap<>();
    private static final String INTENT="tsurails:intent", AT="tsurails:gate", SIDE="tsurails:side";
    static void leaveGate(ServerLevel w,AbstractMinecart c,BlockPos p){
        var locks=LOCKS.get(w);if(locks!=null){var lease=locks.get(c.getUUID());if(lease!=null&&!lease.gate.equals(p)&&!lease.cells.contains(p))locks.remove(c.getUUID());}
        var data=c.getPersistentData();if(data.contains(AT)&&data.getLong(AT)!=p.asLong()){data.remove(AT);data.remove(SIDE);}
        // A committed chain route also survives save/reload while the cart is between signals.
        if(data.contains(INTENT) && (!w.dimension().location().toString().equals(data.getString("tsurails:dim")) || !data.getCompound("tsurails:scope").contains(Long.toString(p.asLong())))){
            data.remove(INTENT);data.remove("tsurails:scope");data.remove("tsurails:dim");
        }
    }
    static Heading reserved(ServerLevel w,AbstractMinecart cart,BlockPos p){var v=LOCKS.get(w);var l=v==null?null:v.get(cart.getUUID());if(l!=null)return l.turns.get(p);
        var saved=cart.getPersistentData().getCompound(INTENT);String k=Long.toString(p.asLong());if(!saved.contains(k))return null;
        int n=saved.getInt(k);return n>=0&&n<4?Heading.values()[n]:null;}
    private static boolean ready(ServerLevel w,BlockPos p){return w.hasChunkAt(p)&&w.areEntitiesLoaded(ChunkPos.asLong(p))&&w.isPositionEntityTicking(p);}
    private static EnumSet<Heading> ports(ServerLevel w,BlockPos p,BlockState s){
        var all=EnumSet.noneOf(Heading.class);if(!(s.getBlock() instanceof BaseRailBlock rail))return all;
        if(rail instanceof RouteRail)return EnumSet.allOf(Heading.class);
        var shape=rail.getRailDirection(s,w,p,null);if(shape.isAscending())throw new Closed();
        switch(shape){case NORTH_SOUTH -> {all.add(Heading.NORTH);all.add(Heading.SOUTH);} case EAST_WEST -> {all.add(Heading.WEST);all.add(Heading.EAST);} case NORTH_EAST -> {all.add(Heading.NORTH);all.add(Heading.EAST);} case NORTH_WEST -> {all.add(Heading.NORTH);all.add(Heading.WEST);} case SOUTH_EAST -> {all.add(Heading.SOUTH);all.add(Heading.EAST);} case SOUTH_WEST -> {all.add(Heading.SOUTH);all.add(Heading.WEST);} default -> throw new Closed();}return all;
    }
    private static final class Closed extends RuntimeException { Closed(){super(null,null,false,false);} }
    private static EnumSet<Heading> edges(ServerLevel w,BlockPos p){
        if(!ready(w,p))throw new Closed();var possible=ports(w,p,w.getBlockState(p));var result=EnumSet.noneOf(Heading.class);
        for(var h:possible){var q=p.relative(RouteRail.dir(h));if(!ready(w,q))throw new Closed();if(ports(w,q,w.getBlockState(q)).contains(h.turn(2)))result.add(h);}
        return result;
    }
    // Flood without travel direction: two paths in the same unsignalled junction must conflict.
    private static void section(ServerLevel w,BlockPos first,Set<BlockPos> cells){
        if(!ready(w,first)||!(w.getBlockState(first).getBlock() instanceof BaseRailBlock))throw new Closed();
        var todo=new ArrayDeque<BlockPos>();todo.add(first);
        while(!todo.isEmpty()) {var p=todo.remove();if(w.getBlockState(p).getBlock() instanceof Signal || !cells.add(p))continue;
            if(cells.size()>LIMIT)throw new Closed();for(var h:edges(w,p))todo.add(p.relative(RouteRail.dir(h)));
        }
    }
    private static boolean occupied(ServerLevel w,AbstractMinecart c,Set<BlockPos> cells){
        if(cells.isEmpty())return true;var byChunk=new HashMap<ChunkPos,List<BlockPos>>();for(var p:cells)byChunk.computeIfAbsent(new ChunkPos(p),k->new ArrayList<>()).add(p);
        for(var group:byChunk.values()) { AABB bounds=new AABB(group.getFirst());for(var p:group)bounds=bounds.minmax(new AABB(p));
            if(!w.getEntitiesOfClass(AbstractMinecart.class,bounds.inflate(.5),other->other!=c&&cells.contains(RailTraffic.railAt(w,other))).isEmpty())return true;
        }return false;
    }
    // A cart created inside a section never passed its entrance signal.
    static boolean reservedByOther(ServerLevel w,AbstractMinecart cart,BlockPos pos) {
        var locks=LOCKS.get(w);
        if(locks==null)return false;
        for(var entry:locks.entrySet()) {
            var lease=entry.getValue();
            if(entry.getKey().equals(cart.getUUID()) || !lease.cells.contains(pos))continue;
            if(w.getEntity(entry.getKey()) instanceof AbstractMinecart owner && owner.isAlive()) {
                var at=RailTraffic.railAt(w,owner);
                if(at.equals(lease.gate) || lease.cells.contains(at))return true;
            }
        }
        return false;
    }
    static boolean holdsGate(ServerLevel w,AbstractMinecart c,BlockPos gate) {
        var locks=LOCKS.get(w);var lease=locks==null?null:locks.get(c.getUUID());
        return lease!=null&&lease.gate.equals(gate);
    }
    private static boolean acquire(ServerLevel w,AbstractMinecart c,BlockPos gate,BlockState state){
        var locks=LOCKS.computeIfAbsent(w,k->new HashMap<>());locks.entrySet().removeIf(e->{var entity=w.getEntity(e.getKey());if(!(entity instanceof AbstractMinecart a)||!a.isAlive())return true;var p=RailTraffic.railAt(w,a);return !p.equals(e.getValue().gate)&&!e.getValue().cells.contains(p);});
        var signal=(Signal)state.getBlock();var h=Heading.valueOf(state.getValue(OneWay.ARROW).name());var p=gate.relative(RouteRail.dir(h));var cells=new HashSet<BlockPos>();var turns=new HashMap<BlockPos,Heading>();
        var own=locks.get(c.getUUID());if(own!=null&&own.gate.equals(gate)){
            if(!signal.boosted)return true;
            // Do not re-launch a cart into a rail turned against its heading while at the gate.
            try{return edges(w,gate).contains(h)&&OneWay.allows(w.getBlockState(p),RouteRail.dir(h));}catch(Closed stop){return false;}
        }
        try{
            if(!edges(w,gate).contains(h)||signal.boosted&&!OneWay.allows(w.getBlockState(p),RouteRail.dir(h)))return false;
            section(w,p,cells);
            if(signal.chain){var seen=new HashSet<BlockPos>();boolean reached=false;
                while(seen.add(p)&&seen.size()<=LIMIT){var s=w.getBlockState(p);
                    if(!OneWay.allows(s,RouteRail.dir(h)))return false;
                    if(s.getBlock() instanceof Signal boundary){
                        if(p.equals(gate))return false;var ahead=p.relative(RouteRail.dir(h));
                        if(!edges(w,p).contains(h)||(signal.boosted||boundary.boosted)&&!OneWay.allows(w.getBlockState(ahead),RouteRail.dir(h)))return false;
                        section(w,ahead,cells);cells.add(p);
                        if(!boundary.chain){reached=true;break;}
                    }else if(s.getBlock() instanceof RouteRail){var exits=edges(w,p);for(var e:Heading.values())if(exits.contains(e)&&!OneWay.allows(w.getBlockState(p.relative(RouteRail.dir(e))),RouteRail.dir(e)))exits.remove(e);
                        var chosen=Route.exit(h,exits,c.getPersistentData().getInt(SIDE),RouteRail.pathExit(c,p,true));if(chosen==null)return false;turns.put(p,chosen);h=chosen;
                    }else{var next=edges(w,p);next.remove(h.turn(2));if(next.size()!=1)return false;h=next.iterator().next();}
                    p=p.relative(RouteRail.dir(h));
                }if(!reached)return false;
            }
        }catch(Closed stop){return false;}
        if(cells.size()>LIMIT||occupied(w,c,cells))return false;
        for(var entry:locks.entrySet())if(!entry.getKey().equals(c.getUUID())&&!Collections.disjoint(cells,entry.getValue().cells))return false;
        var saved=new net.minecraft.nbt.CompoundTag();turns.forEach((point,direction)->saved.putInt(Long.toString(point.asLong()),direction.ordinal()));
        if(!turns.isEmpty()){var scope=new net.minecraft.nbt.CompoundTag();scope.putBoolean(Long.toString(gate.asLong()),true);cells.forEach(cell->scope.putBoolean(Long.toString(cell.asLong()),true));c.getPersistentData().put("tsurails:scope",scope);c.getPersistentData().putString("tsurails:dim",w.dimension().location().toString());c.getPersistentData().put(INTENT,saved);}else{c.getPersistentData().remove(INTENT);c.getPersistentData().remove("tsurails:scope");c.getPersistentData().remove("tsurails:dim");}locks.put(c.getUUID(),new Lease(gate,Set.copyOf(cells),Map.copyOf(turns)));return true;
    }
    static boolean stopAtSignal(ServerLevel w,AbstractMinecart c,BlockPos p,BlockState s){
        if(!(s.getBlock() instanceof Signal)){WAIT.remove(c);c.getPersistentData().remove("tsurails:waiting");return false;}
        var d=s.getValue(OneWay.ARROW);long now=w.getGameTime();var tag=c.getPersistentData();String key="tsurails:waiting";
        if(!tag.contains(AT)||tag.getLong(AT)!=p.asLong()){var locks=LOCKS.get(w);if(locks!=null){var prior=locks.get(c.getUUID());if(prior!=null&&prior.gate.equals(p))locks.remove(c.getUUID());}tag.putLong(AT,p.asLong());tag.putInt(SIDE,RouteRail.input(c));}
        if((WAIT.containsKey(c)&&now<WAIT.get(c))||!acquire(w,c,p,s)){
            if(!WAIT.containsKey(c)||now>=WAIT.get(c))WAIT.put(c,now+4);
            if(!tag.contains(key))tag.putDouble(key,Math.max(.06,Math.min(.4,c.getDeltaMovement().horizontalDistance())));
            c.setDeltaMovement(Vec3.ZERO);return true;
        }
        WAIT.remove(c);if(tag.contains(key)){double v=tag.getDouble(key);tag.remove(key);c.setDeltaMovement(d.getStepX()*v,0,d.getStepZ()*v);}
        if(((Signal)s.getBlock()).boosted){var h=Heading.valueOf(d.name());RailThrust.start(w,p,c,RailThrust.tangent(h,h));}
        if(!s.getValue(Signal.GREEN)){w.setBlock(p,s.setValue(Signal.GREEN,true),2);w.scheduleTick(p,s.getBlock(),8);}
        return false;
    }
}
