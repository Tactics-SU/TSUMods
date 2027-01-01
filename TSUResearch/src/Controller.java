package su.tactics.research;

import com.mojang.serialization.MapCodec;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import su.tactics.engineering.api.Engineering;
import su.tactics.engineering.api.FixedLayout.Origin;
import su.tactics.multiblocks.api.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import su.tactics.research.Selection.Signal;
import static su.tactics.multiblocks.api.Inspection.Status.*;

/** The desk shares Lab persistence, but has no layout property or projection. */
final class Controller extends Laboratory {
    static final EnumProperty<Origin> ORIGIN=EnumProperty.create("origin",Origin.class);
    private static final Map<Origin,Blueprint> plans=new EnumMap<>(Origin.class);
    private static final Map<Origin,List<Blueprint.Cell>> chambers=new EnumMap<>(Origin.class);
    static List<Blueprint.Cell> chambers(BlockState state) { return chambers.get(state.getValue(ORIGIN)); }

    Controller(Properties properties) {
        super(properties);
        // Missing property in old chunk palettes must decode as LEGACY.
        registerDefaultState(defaultBlockState().setValue(ORIGIN,Origin.LEGACY));
    }
    @Override protected MapCodec<Laboratory> codec() { return simpleCodec(Controller::new); }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(ORIGIN);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return super.getStateForPlacement(context).setValue(ORIGIN,Origin.LOWER_LEFT);
    }

    static void registerPlans(Block controller) {
        for(var origin:Origin.values()) {
            var id=ResourceLocation.parse("tsuresearch:ik1");
            if(origin!=Origin.LEGACY) id=id.withSuffix("_"+origin.getSerializedName());
            var layout=mechanicalLayout(controller.defaultBlockState().setValue(ORIGIN,origin));
            var plan=Engineering.registerModular(id,controller,layout,modules(),
                p -> new Multiblocks.Entry(p,controller,s->s.getValue(HORIZONTAL_FACING),controller,
                    stack->false,level->true),
                new Features.Profile(key(origin),List.of(),List.of(),(level,pos)->{
                    var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
                    if(chunk==null) return false;
                    var state=chunk.getBlockState(pos);
                    return state.is(controller) && state.getValue(ORIGIN)==origin;
                },null));
            plans.put(origin,plan);
            chambers.put(origin,plan.cells().stream().filter(c->c.option("empty")!=null).toList());
        }
    }
    static Blueprint plan(BlockState state) { return plans.get(state.getValue(ORIGIN)); }
    private static String key(Origin origin) { return "layout.tsuresearch."+origin.getSerializedName(); }
    private static boolean edge(int v) { return v==0 || v==3; }
    private static boolean frame(Blueprint.Cell cell) {
        var p=cell.at();
        int sides=(edge(p.getX())?1:0)+(edge(p.getY())?1:0)+(edge(p.getZ())?1:0);
        // Legacy has functional blocks on some edges and fixed casing in the roof centre.
        return sides>=2 && cell.choices().size()==1 && cell.option("casing")!=null;
    }
    private static Signal inspect(ServerLevel level,BlockPos pos,BlockState state,Origin origin,boolean hints) {
        var result=Inspection.inspect(level,plans.get(origin),pos,state.getValue(HORIZONTAL_FACING),
                Inspection.Availability.TICKING,hints);
        if(result.status()==VALID) return Signal.COMPLETE;
        if(result.status()==UNLOADED) return Signal.UNKNOWN;
        if(!hints) return Signal.NONE;
        boolean module=false, intact=true;
        for(var detail:result.details()) {
            var match=detail.match();
            if(frame(detail.cell()) && match==null) intact=false;
            if(match!=null && !match.isAir() && match.role().startsWith("module:")) module=true;
        }
        return intact ? Signal.FRAME : module ? Signal.CLUE : Signal.NONE;
    }

    static void choose(ServerLevel level,Mechanical machine,boolean hints) {
        var state=machine.getBlockState();
        var pos=machine.getBlockPos();
        var current=state.getValue(ORIGIN);
        var match=Selection.resolve(current,o->inspect(level,pos,state,o,hints));
        if(match!=null && match!=current)
            level.setBlockAndUpdate(pos,state.setValue(ORIGIN,match));
    }

    // Only incomplete controllers watch for changes. A neighbour update cannot see the far wall.
    // Keep an exact, transient snapshot of the union, not five overlapping inspections per tick.
    static final class Watch {
        private final Direction front;
        private final BlockPos[] positions;
        private final Selection.Changes changes;

        Watch(ServerLevel level,BlockPos pos,BlockState state) {
            this(level,pos,state,plans.values());
        }
        Watch(ServerLevel level,BlockPos pos,BlockState state,Collection<Blueprint> choices) {
            front=state.getValue(HORIZONTAL_FACING);
            positions=choices.stream().flatMap(plan->plan.cells().stream()
                .map(cell->plan.world(pos,front,cell))).filter(p->!p.equals(pos))
                .distinct().toArray(BlockPos[]::new);
            changes=new Selection.Changes(positions.length);
            sample(level);
        }
        boolean rotated(BlockState state) { return front!=state.getValue(HORIZONTAL_FACING); }
        boolean unavailable() { return changes.unavailable; }
        boolean sample(ServerLevel level) {
            return changes.sample(level.getGameTime(),i->{
                var p=positions[i];
                var chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
                return chunk==null || !level.shouldTickBlocksAt(p) ? null : chunk.getBlockState(p);
            });
        }
    }

    static void watch(ServerLevel level,Mechanical machine) {
        var state=machine.getBlockState();
        var pos=machine.getBlockPos();
        var watch=machine.watch;
        if(watch==null || watch.rotated(state)) {
            machine.watch=new Watch(level,pos,state);
            if(watch!=null) choose(level,machine,true); // facing changed
            return;
        }
        if(watch.sample(level)) choose(level,machine,true);
    }

    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity entity,ItemStack stack) {
        super.setPlacedBy(level,pos,state,entity,stack);
        if(level instanceof ServerLevel server && server.getBlockEntity(pos) instanceof Mechanical machine) {
            machine.checkOnLoad=false;
            choose(server,machine,true);
            // Capture before the next placement, even if the whole wall arrives in this tick.
            machine.watch=new Watch(server,pos,state);
        }
    }
}
