package su.tactics.multiblocks.api;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.FluidState;
import static su.tactics.multiblocks.api.Blueprint.*;

public final class Inspection {
    public enum Availability { LOADED, TICKING }
    public enum Status { VALID, INVALID, UNLOADED }
    public enum Error { UNAVAILABLE, WRONG_PART, OBSTRUCTED, NO_SUPPORT, TOO_FEW, TOO_MANY, RULE }
    public record Issue(Error error, String key, BlockPos pos, String role) {}
    public record Detail(Cell cell, BlockPos pos, BlockState actual, Option match) {}
    public record Result(Status status, List<Issue> issues, Map<String,List<BlockPos>> roles, List<Detail> details) {
        public List<BlockPos> positions(String role) { return roles.getOrDefault(role,List.of()); }
        public Optional<Issue> issue(String key) { return issues.stream().filter(i->key.equals(i.key)).findFirst(); }
    }
    private Inspection() {}
    public static Result inspect(ServerLevel level, Blueprint plan, BlockPos at, Direction front,
                                 Availability mode, boolean detailed) {
        if(!level.getServer().isSameThread()) throw new IllegalStateException("Server thread only");
        return scan(new View(level,mode),plan,at,front,detailed);
    }
    public static Result preview(Level level, Blueprint plan, BlockPos at, Direction front) {
        if(!level.isClientSide) throw new IllegalArgumentException("Client only");
        return scan(new View(level,Availability.LOADED),plan,at,front,true);
    }
    // Never pass the loading Level to shape queries.
    interface Source {
        BlockState getBlockState(BlockPos p);
        boolean unavailable();
        boolean air(BlockState s);
        boolean sturdy(BlockState s,BlockPos p);
    }
    static final class View implements BlockGetter, Source {
        public boolean unavailable(){return unavailable;}
        public boolean air(BlockState s){return s.isAir();}
        public boolean sturdy(BlockState s,BlockPos p){return s.isFaceSturdy(this,p,Direction.UP);}
        final Level level;
        final Availability mode;
        boolean unavailable;
        View(Level l,Availability m){ level=l; mode=m; }
        public int getHeight(){return level.getHeight();}
        public int getMinBuildHeight(){return level.getMinBuildHeight();}
        public BlockEntity getBlockEntity(BlockPos p){return null;}
        public FluidState getFluidState(BlockPos p){return getBlockState(p).getFluidState();}
        public BlockState getBlockState(BlockPos p){
            var chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
            if(chunk==null || mode==Availability.TICKING && !((ServerLevel)level).shouldTickBlocksAt(p)){
                unavailable=true;
                return net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            }
            return chunk.getBlockState(p);
        }
    }
    static Result scan(Source v, Blueprint plan, BlockPos at, Direction front, boolean detailed) {
        var acc=new Acc(plan);
        for(var c:plan.cells()){
            var p=plan.world(at,front,c);
            var s=v.getBlockState(p);
            Option match=null;
            Error error=null;
            if(!v.unavailable()) switch(c.kind()){
                case PART -> {
                    var empty=c.airOption();
                    if(empty!=null && acc.selected==null)
                        throw new IllegalArgumentException("Optional slots require Features.register and a count rule");
                    if(empty!=null && v.air(s)) match=empty;
                    else for(var o:c.choices()) if(!o.isAir() && o.matches().test(s,front)){match=o;break;}
                    if(match==null) error=empty==null?Error.WRONG_PART:Error.OBSTRUCTED;
                }
                case AIR -> {if(!v.air(s)) error=Error.OBSTRUCTED;}
                case SUPPORT -> {if(!v.sturdy(s,p)) error=Error.NO_SUPPORT;}
            }
            if(v.unavailable()) return unavailable(c,p);
            acc.add(c,p,match,error);
            if(detailed) acc.details.add(new Detail(c,p,s,match));
        }
        return acc.finish();
    }
    static Result unavailable(Cell c, BlockPos p) {
        return new Result(Status.UNLOADED,List.of(new Issue(Error.UNAVAILABLE,c.key(),p,null)),Map.of(),List.of());
    }
    static final class Acc {
        final Blueprint plan;
        final List<Detail> details=new ArrayList<>();
        final List<Issue> issues=new ArrayList<>();
        final Map<String,List<BlockPos>> roles=new LinkedHashMap<>();
        final Map<String,String> selected;
        Acc(Blueprint plan){
            this.plan=plan;
            selected=Features.of(plan).rules().isEmpty()?null:new LinkedHashMap<>();
        }
        void add(Cell c,BlockPos p,Option match,Error error){
            if(error!=null) issues.add(new Issue(error,c.key(),p,null));
            if(match==null) return;
            var role=match.role();
            if(selected!=null) selected.put(c.key(),role);
            var places=roles.computeIfAbsent(role,k->new ArrayList<>());
            places.add(p.immutable());
            for(var l:plan.limits()) if(l.role().equals(role)&&places.size()>l.max())
                issues.add(new Issue(Error.TOO_MANY,c.key(),p,role));
        }
        Result finish(){
            for(var l:plan.limits()) if(roles.getOrDefault(l.role(),List.of()).size()<l.min())
                issues.add(new Issue(Error.TOO_FEW,null,null,l.role()));
            if(selected!=null){
                var values=Map.copyOf(selected);
                var groups=OptionalParts.groups(plan);
                boolean incomplete=issues.stream().anyMatch(i->i.error()==Error.WRONG_PART)
                    || (!groups.isEmpty() && plan.cells().stream().anyMatch(c->c.airOption()!=null&&!values.containsKey(c.key())));
                for(var rule:Features.of(plan).rules()){
                    // Scoped group rules can count installed parts even in an unfinished casing.
                    if(incomplete && !OptionalParts.scoped(rule,groups)) continue;
                    if(!rule.accepts().test(values))
                        issues.add(new Issue(Error.RULE,null,null,rule.translationKey()));
                }
            }
            roles.replaceAll((r,p)->List.copyOf(p));
            return new Result(issues.isEmpty()?Status.VALID:Status.INVALID,List.copyOf(issues),
                              Collections.unmodifiableMap(roles),List.copyOf(details));
        }
    }
}
