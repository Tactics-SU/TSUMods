package su.tactics.multiblocks.api;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Cuboids.Shape;

/** A complete, validated choice of parts, not a placement authorisation. */
public final class ExactBlueprint {
    /** Implemented by the EMI preview widget. No EMI types in the common API. */
    @FunctionalInterface public interface Source { ExactBlueprint snapshot(); }

    /** Untrusted selection. Shape is null exactly for fixed recipes. */
    public record Selection(ResourceLocation id, Shape shape, Map<String,String> roles) {
        public Selection {
            Objects.requireNonNull(id);
            roles=Map.copyOf(roles);
        }
    }

    /** Offset from the controller. Only PART has a choice and a directional model. */
    public record Tile(Cell cell, BlockPos offset, Direction front, Option choice) {
        public Tile { offset=offset.immutable(); }
        public String key(){return cell.key();}
        public Kind kind(){return cell.kind();}
        public Optional<BlockState> model(){
            if(kind()!=Kind.PART) return Optional.empty();
            var state=Objects.requireNonNull(choice.model().apply(front),"Missing part model");
            if(!matchesChoice(state)) throw new IllegalStateException("Incompatible model: "+key());
            return Optional.of(state);
        }
        // Inspection awards the role to the first match, not just any matching option.
        boolean matchesChoice(BlockState state){
            for(var option:cell.choices()) if(!option.isAir() && option.matches().test(state,front)) return option==choice;
            return false;
        }
    }

    private final Selection selection;
    private final Blueprint plan;
    private final BlockPos min,max;

    private ExactBlueprint(Selection selection, Blueprint plan){
        this.selection=selection;
        this.plan=plan;
        var lo=plan.origin();var hi=lo;
        for(var c:plan.cells()){
            var p=c.at();
            lo=new BlockPos(Math.min(lo.getX(),p.getX()),Math.min(lo.getY(),p.getY()),Math.min(lo.getZ(),p.getZ()));
            hi=new BlockPos(Math.max(hi.getX(),p.getX()),Math.max(hi.getY(),p.getY()),Math.max(hi.getZ(),p.getZ()));
        }
        min=lo;max=hi;
    }
    public Selection selection(){return selection;}
    public BlockPos origin(){return plan.origin();}
    public BlockPos min(){return min;}
    public BlockPos max(){return max;}
    public BlockPos size(){return max.subtract(min).offset(1,1,1);}

    /** Resolve against this side's registry, never against a client-provided plan or states. */
    public static ExactBlueprint resolve(Selection input){
        var initial=Multiblocks.entries().stream().map(Multiblocks.Entry::plan)
            .filter(b->b.id().equals(input.id())).findFirst()
            .orElseThrow(()->new IllegalArgumentException("Unknown blueprint: "+input.id()));
        var family=Cuboids.of(initial);
        if((family==null)!=(input.shape()==null)) throw new IllegalArgumentException("Wrong shape kind");
        var plan=family==null?initial:family.plan(input.shape());
        if(!Features.valid(plan,input.roles())) throw new IllegalArgumentException("Invalid part selection");
        return new ExactBlueprint(input,plan);
    }

    /** Capture all choices, independent of layer visibility or camera. */
    public static ExactBlueprint capture(ResourceLocation id, Shape shape, Map<Cell,Option> choices){
        var roles=new LinkedHashMap<String,String>();
        choices.forEach((cell,option)->{
            if(cell.kind()!=Kind.PART || !option.equals(cell.option(option.role())) ||
               roles.putIfAbsent(cell.key(),option.role())!=null)
                throw new IllegalArgumentException("Invalid choice: "+cell.key());
        });
        return resolve(new Selection(id,shape,roles));
    }

    /** Omitted coordinates are untouched. AIR and SUPPORT are requirements, not operations. */
    public List<Tile> layout(Direction front){
        if(!front.getAxis().isHorizontal()) throw new IllegalArgumentException("Horizontal front required");
        return plan.cells().stream().map(c->{
            var choice=c.kind()==Kind.PART?c.option(selection.roles().get(c.key())):null;
            var offset=plan.world(BlockPos.ZERO,front,c);
            if(choice!=null && choice.isAir()) return new Tile(Cell.air(c.key(),c.at()),offset,front,null);
            return new Tile(c,offset,front,choice);
        }).toList();
    }
}
