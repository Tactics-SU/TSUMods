package su.tactics.multiblocks.api;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Ordered once at registration. First choice is the recommended layout. */
public record Blueprint(ResourceLocation id, BlockPos origin, List<Cell> cells, List<Limit> limits) {
    public record Option(String role, Function<Direction,BlockState> model,
                         BiPredicate<BlockState,Direction> matches) {
        public Option {
            if(role.isBlank()) throw new IllegalArgumentException("Empty role");
            Objects.requireNonNull(model);
            Objects.requireNonNull(matches);
        }
        private static final Function<Direction,BlockState> AIR_MODEL=
            f->net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        public static Option air(String role){return new Option(role,AIR_MODEL,(s,f)->s.isAir());}
        public boolean isAir(){return model==AIR_MODEL;}
        public static Option block(String role, Block block) {
            return new Option(role, f -> block.defaultBlockState(), (state,f) -> state.is(block));
        }
    }
    public enum Kind { PART, AIR, SUPPORT }
    public record Cell(String key, BlockPos at, Kind kind, List<Option> choices) {
        public Cell {
            at=at.immutable();
            choices=List.copyOf(choices);
            Objects.requireNonNull(kind);
            if(key.isBlank() || (kind==Kind.PART)==choices.isEmpty()
                    || choices.stream().map(Option::role).distinct().count()!=choices.size())
                throw new IllegalArgumentException(key);
        }
        public Option airOption(){
            for(var o:choices) if(o.isAir()) return o;
            return null;
        }
        public static Cell part(String key, BlockPos at, Option... options) {
            return new Cell(key,at,Kind.PART,List.of(options));
        }
        public static Cell air(String key, BlockPos at) { return new Cell(key,at,Kind.AIR,List.of()); }
        public static Cell support(String key, BlockPos at) { return new Cell(key,at,Kind.SUPPORT,List.of()); }
        public Option option(String role) {
            for(var o:choices) if(o.role.equals(role)) return o;
            return null;
        }
    }
    public record Limit(String role,int min,int max) {
        public Limit { if(min<0 || max<min) throw new IllegalArgumentException(role); }
    }
    public Blueprint {
        Objects.requireNonNull(id);
        origin=origin.immutable();
        cells=cells.stream().sorted(Comparator.comparing(Cell::at)).toList();
        limits=List.copyOf(limits);
        var keys=new HashSet<String>();
        var positions=new HashSet<BlockPos>();
        boolean anchored=false;
        for(var c:cells) {
            if(!keys.add(c.key)||!positions.add(c.at)) throw new IllegalArgumentException(c.key);
            if(c.at.equals(origin) && c.kind==Kind.PART && c.airOption()==null) anchored=true;
            if(c.airOption()!=null && (c.choices.size()<2 || c.choices.stream().filter(Option::isAir).count()!=1))
                throw new IllegalArgumentException("Invalid air alternative: "+c.key);
        }
        if(!anchored) throw new IllegalArgumentException("Missing anchor");
        keys.clear();
        for(var l:limits) {
            long n=cells.stream().filter(c->c.kind==Kind.PART && c.choices.getFirst().role.equals(l.role)).count();
            if(!keys.add(l.role)||n<l.min||n>l.max) throw new IllegalArgumentException("Invalid preset: "+l.role);
        }
    }
    public BlockPos world(BlockPos anchor, Direction front, Cell cell) {
        var p=cell.at;
        if(!front.getAxis().isHorizontal()) throw new IllegalArgumentException("Horizontal front required");
        var back=front.getOpposite();
        var right=back.getClockWise();
        int x=p.getX()-origin.getX(), z=p.getZ()-origin.getZ();
        return anchor.offset(x*right.getStepX()+z*back.getStepX(),p.getY()-origin.getY(),
                             x*right.getStepZ()+z*back.getStepZ());
    }
}
