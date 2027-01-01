package su.tactics.engineering;

import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
import su.tactics.engineering.api.FixedLayout;
import su.tactics.engineering.api.FixedLayout.Origin;
import su.tactics.multiblocks.api.Blueprint;
import su.tactics.multiblocks.api.Blueprint.Cell;
import su.tactics.multiblocks.api.Blueprint.Limit;
import su.tactics.multiblocks.api.Blueprint.Option;

/** Registration-time adapter. The consumer supplies its own ID, anchor and optional module.
 * Rows start at the front. X runs to the viewer's right. Only the first choice is projected
 * by default; all choices count towards the same global port limit. */
public final class FixedPattern {
    private FixedPattern() {}

    // Geometry is independent of orientation, level, speed and current stress.
    private record Design(Block controller, Block module, int maxInputs, Origin origin) {
        Design(Block controller, FixedLayout layout) {
            this(Objects.requireNonNull(controller),layout.module(),layout.maxInputs(),layout.origin());
        }
    }
    record Definition(Blueprint plan, ModuleGroup group) {}
    private static final ConcurrentHashMap<Design,Definition> DESIGNS = new ConcurrentHashMap<>();

    public static Blueprint registerModular(ResourceLocation id, Block controller, FixedLayout layout,
            List<Block> allowed, Function<Blueprint,su.tactics.multiblocks.api.Multiblocks.Entry> entry,
            su.tactics.multiblocks.api.Features.Profile profile) {
        var key=new Design(controller,layout);
        return DESIGNS.compute(key,(k,previous)->{
            if(previous!=null)throw new IllegalArgumentException("Already configured: "+previous.plan().id());
            var group=new ModuleGroup(layout.module(),allowed);
            var base=template(id,k::controller,k::module,k.maxInputs(),k.origin());
            var plan=group.register(base,controller,entry,profile);
            return new Definition(plan,group);
        }).plan();
    }

    private static final String[][] LAYERS = {
        {"#Cp#", "P##P", "p##p", "#Dp#"},
        {"#gg#", "g..g", "gM.g", "#gg#"},
        {"#gg#", "g..g", "g..g", "#gg#"},
        {"####", "####", "####", "####"}
    };

    public static Blueprint create(ResourceLocation id, Block controller, FixedLayout layout) {
        var key = new Design(controller,layout);
        var def = DESIGNS.computeIfAbsent(key, k -> new Definition(template(id, k::controller,
            k.module()==null ? null : k::module, k.maxInputs(),k.origin()),null));
        if(def.group()!=null)throw new IllegalArgumentException("Modular design already registered");
        var result=def.plan();
        if (!result.id().equals(id)) throw new IllegalArgumentException("Conflicting blueprint IDs: "+id+" / "+result.id());
        return result;
    }

    static Definition forInspection(Block controller, FixedLayout layout) {
        var plan=DESIGNS.get(new Design(controller,layout));
        if (plan!=null) return plan;
        // An older controller may never register a preview. Still validate with the same API.
        var id=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(controller);
        create(layout.origin()==Origin.LEGACY ? id : id.withSuffix("_"+layout.origin().getSerializedName()),controller,layout);
        return DESIGNS.get(new Design(controller,layout));
    }

    private static Option controller(Supplier<Block> block) {
        return new Option("controller",
            front -> block.get().defaultBlockState().setValue(HORIZONTAL_FACING,front),
            (state,front) -> state.is(block.get()) && state.getValue(HORIZONTAL_FACING)==front);
    }

    private static Option drive(Function<Direction,Direction> normal) {
        return new Option("drive",
            front -> Drive.oriented(Parts.DRIVE.get().defaultBlockState(),normal.apply(front)),
            (state,front) -> state.is(Parts.DRIVE.get()) && Drive.direction(state)==normal.apply(front));
    }

    private static Direction normal(BlockPos p, Direction front) {
        if(p.getY()==0)return Direction.DOWN;
        if(p.getY()==3)return Direction.UP;
        if(p.getX()==0)return front.getClockWise();
        if(p.getX()==3)return front.getCounterClockWise();
        return p.getZ()==0 ? front : front.getOpposite();
    }

    private static boolean edge(int v) { return v==0 || v==3; }

    private static Cell surface(String key, BlockPos p, Option casing, Option glass, Option inlet, int max) {
        int x=p.getX(), y=p.getY(), z=p.getZ();
        // Exactly one boundary coordinate: the central 2x2 of one face.
        if((edge(x)?1:0)+(edge(y)?1:0)+(edge(z)?1:0)!=1)return Cell.part(key,p,casing);
        var shaft=drive(front -> normal(p,front));
        if(x==1 && y==1 && z==3)return Cell.part(key,p,shaft,glass,casing,inlet);
        if(y==1 && z==1 && (x==0 || x==3 && max>1))return Cell.part(key,p,inlet,glass,casing,shaft);
        if(y==3)return Cell.part(key,p,casing,inlet,shaft,plain("data",() -> Parts.DATA.get()));
        if(y==0)return Cell.part(key,p,casing,inlet,shaft);
        return Cell.part(key,p,glass,casing,inlet,shaft);
    }

    private static Option plain(String role, Supplier<Block> block) {
        return new Option(role, front -> block.get().defaultBlockState(), (state,front) -> state.is(block.get()));
    }

    static Blueprint template(ResourceLocation id, Supplier<Block> controller, Supplier<Block> module, int max, Origin origin) {
        if (max < 1 || max > 4) throw new IllegalArgumentException("inlet limit");
        var anchor = module==null ? plain("controller",controller) : controller(controller);
        var drive = drive(Direction::getOpposite);
        var pivot = new BlockPos(origin.x(),origin.y(),0);
        boolean legacy = origin==Origin.LEGACY;
        var inlet = plain("port",() -> Parts.PORT.get());
        var casing = plain("casing",() -> Parts.CASE.get());
        var glass = plain("glass",() -> Blocks.GLASS);
        var cells = new ArrayList<Cell>();
        int examples=0;
        for(int y=0;y<(module==null ? 1 : LAYERS.length);y++) {
            for(int z=0;z<4;z++) for(int x=0;x<4;x++) {
                var at=new BlockPos(x,y,z);
                String key="cell_"+x+"_"+y+"_"+z;
                if(!legacy && (edge(x)||edge(y)||edge(z))) {
                    cells.add(at.equals(pivot) ? Cell.part("controller",at,anchor) :
                        surface(key,at,casing,glass,inlet,max));
                    continue;
                }
                cells.add(switch(LAYERS[y][z].charAt(x)) {
                    case 'C' -> Cell.part("controller",at,anchor);
                    case 'D' -> Cell.part("drive",at,drive);
                    case 'M' -> Cell.part("module",at,plain("module",module));
                    case '.' -> Cell.air(key,at);
                    case '#' -> y==3 && x==1 && z==0
                        ? Cell.part(key,at,casing,plain("data",() -> Parts.DATA.get()))
                        : Cell.part(key,at,casing);
                    case 'g' -> Cell.part(key,at,glass,casing,inlet);
                    case 'p' -> Cell.part(key,at,casing,inlet);
                    case 'P' -> examples++ < max ? Cell.part(key,at,inlet,casing) : Cell.part(key,at,casing,inlet);
                    default -> throw new IllegalStateException(key);
                });
            }
        }
        var ports=new Limit("port",1,max);
        return new Blueprint(id,pivot,cells,legacy ? List.of(ports) :
            List.of(new Limit("drive",1,1),ports,new Limit("data",0,1)));
    }
}
