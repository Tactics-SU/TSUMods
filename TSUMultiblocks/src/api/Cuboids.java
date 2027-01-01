package su.tactics.multiblocks.api;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Inspection.*;

/** A family has one registry ID. Only materialize shapes actually used by a controller or viewer. */
public final class Cuboids {
    private Cuboids() {}
    public record Axis(int min,int max,int step) {
        public Axis {
            if(min<3 || max<min || max>64 || step<1 || (max-min)%step!=0)
                throw new IllegalArgumentException("Invalid axis");
        }
        public boolean allows(int n){return min<=n && n<=max && (n-min)%step==0;}
        public int cycle(int n,int delta){return min+step*Math.floorMod((n-min)/step+delta,(max-min)/step+1);}
    }
    public enum Region { CONTROLLER, CORNER, EDGE, FLOOR, ROOF, WALL, INSIDE }
    /** Local dimensions and controller coordinates on z=0. */
    public record Shape(int width,int height,int depth,int x,int y) {
        public Shape {
            if(width<3||height<3||depth<3||x<1||x>=width-1||y<1||y>=height-1)
                throw new IllegalArgumentException("Controller must be inside the front face");
        }
        public BlockPos origin(){return new BlockPos(x,y,0);}
        public Region region(BlockPos p){
            if(p.equals(origin()))return Region.CONTROLLER;
            int edges=(end(p.getX(),width)?1:0)+(end(p.getY(),height)?1:0)+(end(p.getZ(),depth)?1:0);
            return switch(edges){
                case 3 -> Region.CORNER;
                case 2 -> Region.EDGE;
                case 1 -> p.getY()==0?Region.FLOOR:p.getY()==height-1?Region.ROOF:Region.WALL;
                default -> Region.INSIDE;
            };
        }
        private static boolean end(int n,int size){return n==0||n==size-1;}
        public String dimensions(){return width+"×"+height+"×"+depth;}
        public BlockPos min(BlockPos anchor,Direction front){return corner(anchor,front,true);}
        public BlockPos max(BlockPos anchor,Direction front){return corner(anchor,front,false);}
        private BlockPos corner(BlockPos a,Direction front,boolean min){
            if(!front.getAxis().isHorizontal())throw new IllegalArgumentException("Horizontal front required");
            var back=front.getOpposite();var right=back.getClockWise();
            var lo=a.relative(right,-x).below(y);
            var hi=lo.relative(right,width-1).above(height-1).relative(back,depth-1);
            return min?BlockPos.min(lo,hi):BlockPos.max(lo,hi);
        }
        public boolean contains(BlockPos anchor,Direction front,BlockPos pos){
            var lo=min(anchor,front);var hi=max(anchor,front);
            return BlockPos.min(lo,pos).equals(lo)&&BlockPos.max(hi,pos).equals(hi);
        }
    }
    @FunctionalInterface public interface Pattern { Cell cell(Shape shape,BlockPos pos,Region region); }
    public record Match(Shape shape, Blueprint plan, Result result) {}
    private static final Map<ResourceLocation,Family> families=new HashMap<>();
    public static Family of(Blueprint plan){return families.get(plan.id());}
    public static void register(Family family,Multiblocks.Entry entry,Features.Profile profile){
        if(entry.plan()!=family.initial())throw new IllegalArgumentException("Register family.initial()");
        Features.register(entry,profile);
        families.put(entry.plan().id(),family);
    }
    public static final class Family {
        private final ResourceLocation id;
        public final Axis width,height,depth;
        private final Predicate<Shape> allowed;
        private final Predicate<BlockState> shell,frame;
        private final Pattern pattern;
        private final Function<Shape,List<Limit>> limits;
        private final Map<Shape,Blueprint> cache=new LinkedHashMap<>(16,.75f,true);
        private final Blueprint initial;
        private final Shape minimum;
        public Family(ResourceLocation id,Axis width,Axis height,Axis depth,Predicate<Shape> allowed,
                      Predicate<BlockState> shell,Predicate<BlockState> frame,Pattern pattern,Function<Shape,List<Limit>> limits){
            this.id=id;this.width=width;this.height=height;this.depth=depth;this.allowed=allowed;
            this.shell=shell;this.frame=frame;this.pattern=pattern;this.limits=limits;
            minimum=example(width.min,height.min,depth.min);
            initial=plan(minimum);
        }
        public Blueprint initial(){return initial;}
        public Shape example(int w,int h,int d){
            if(!width.allows(w)||!height.allows(h)||!depth.allows(d))throw new IllegalArgumentException("Invalid dimensions");
            for(int y=1;y<h-1;y++)for(int x=1;x<w-1;x++){
                var s=new Shape(w,h,d,x,y);if(allowed.test(s))return s;
            }
            throw new IllegalArgumentException("No legal anchor for dimensions");
        }
        public boolean accepts(Shape s){return width.allows(s.width)&&height.allows(s.height)&&depth.allows(s.depth)&&allowed.test(s);}
        public synchronized Blueprint plan(Shape s){
            if(!accepts(s))throw new IllegalArgumentException("Unsupported shape");
            if(initial!=null && s.equals(defaultShape()))return initial;
            var b=cache.get(s);if(b!=null)return b;
            var cells=new ArrayList<Cell>();
            for(int y=0;y<s.height;y++)for(int z=0;z<s.depth;z++)for(int x=0;x<s.width;x++){
                var p=new BlockPos(x,y,z);var c=pattern.cell(s,p,s.region(p));
                if(!p.equals(c.at()))throw new IllegalArgumentException("Misplaced cell");
                cells.add(c);
            }
            b=new Blueprint(id,s.origin(),cells,limits.apply(s));
            if(cache.size()>=8) cache.remove(cache.keySet().iterator().next());
            cache.put(s,b);return b;
        }
        public Shape defaultShape(){return minimum;}

        public Match inspect(ServerLevel level,BlockPos anchor,Direction front,Availability mode,Shape last,boolean detailed){
            if(!level.getServer().isSameThread())throw new IllegalStateException("Server thread only");
            return scan(new Inspection.View(level,mode),anchor,front,last,detailed);
        }
        public Match preview(Level level,BlockPos anchor,Direction front,Shape last){
            return scan(new Inspection.View(level,Availability.LOADED),anchor,front,last,true);
        }
        // The first shell on each ray is forced: it cannot be inside any larger valid box.
        private int ray(Inspection.Source view,BlockPos start,Direction dir,int max,Predicate<BlockState> marker){
            for(int i=1;i<=max;i++){
                var state=view.getBlockState(start.relative(dir,i));
                if(view.unavailable())return -1;
                if(marker.test(state))return i;
            }
            return 0;
        }
        private static int[] span(Axis axis,int a,int b,int old,int pivot){
            if(a>0 && b>0)return new int[]{a+b+1,a};
            if(a<=0 && b<=0)return new int[]{old,pivot};
            int n=old;
            while(n<Math.max(a,b)+2 && n<axis.max)n+=axis.step;
            return new int[]{n,a>0?a:n-1-b};
        }
        Match scan(Inspection.Source view,BlockPos at,Direction front,Shape last,boolean detailed){
            if(!front.getAxis().isHorizontal())throw new IllegalArgumentException("Horizontal front required");
            var old=last!=null && accepts(last)?last:defaultShape();
            var back=front.getOpposite();var right=back.getClockWise();var inside=at.relative(back);
            var dirs=new Direction[]{right.getOpposite(),right,Direction.DOWN,Direction.UP,back};
            int[] d=new int[5];boolean unknown=false,closed=true;
            var first=view.getBlockState(inside);
            if(view.unavailable())unknown=true;
            boolean blocked=!unknown && shell.test(first);
            if(!blocked && !unknown)for(int i=0;i<5;i++){
                int max=(i<2?width:i<4?height:depth).max-2;
                d[i]=ray(view,inside,dirs[i],max,shell);
                if(d[i]<0){unknown=true;break;}
                if(d[i]==0)closed=false;
            }
            // Front edge markers provide a hint before the walls exist. Never override a closed shell.
            boolean conflict=false;
            if(!closed && !unknown)for(int i=0;i<4;i++){
                int edge=ray(view,at,dirs[i],(i<2?width:height).max-2,frame);
                if(edge<0){unknown=true;break;}
                if(edge>0 && d[i]>0 && edge!=d[i])conflict=true;
                if(edge>0){
                    d[i]=edge;
                    // Trace the side face between the front and rear ribs. Only a distinct
                    // frame material can establish depth before the rear wall is filled.
                    int rear=ray(view,at.relative(dirs[i],edge),back,depth.max-1,frame);
                    if(rear<0){unknown=true;break;}
                    if(rear>=depth.min-1){
                        if(d[4]>0 && d[4]!=rear-1)conflict=true;
                        d[4]=rear-1;
                    }
                }
            }
            if(unknown){
                var b=plan(old);
                return new Match(old,b,new Result(Status.UNLOADED,List.of(new Issue(Inspection.Error.UNAVAILABLE,null,null,null)),Map.of(),List.of()));
            }
            var shape=old;
            if(!blocked && !conflict){
                var w=span(width,d[0],d[1],old.width,old.x);var h=span(height,d[2],d[3],old.height,old.y);
                var candidate=new Shape(w[0],h[0],d[4]>0?d[4]+2:old.depth,w[1],h[1]);
                if(accepts(candidate))shape=candidate;
            }
            var b=plan(shape);
            var result=Inspection.scan(view,b,at,front,detailed);
            // Five hits alone do not prove a wall. A stray interior panel can intercept
            // a ray. If validation failed, don't shrink past a still-present old rib.
            if(closed && result.status()==Status.INVALID && !shape.equals(old)){
                int[] before={old.x,old.width-1-old.x,old.y,old.height-1-old.y};
                for(int i=0;i<4;i++){
                    boolean side=d[i]<before[i], rear=d[4]+2<old.depth;
                    if(!side && !rear)continue;
                    var edge=at.relative(dirs[i],before[i]);
                    if(!side)edge=edge.relative(back,old.depth-1);
                    var state=view.getBlockState(edge);
                    if(view.unavailable()||frame.test(state)){
                        var prior=plan(old);
                        return new Match(old,prior,Inspection.scan(view,prior,at,front,detailed));
                    }
                }
            }
            if(result.status()==Status.UNLOADED && !shape.equals(old))
                return new Match(old,plan(old),result);
            if(result.status()==Status.VALID && (blocked||!closed||shape.x!=d[0]||shape.width-1-shape.x!=d[1]
                    ||shape.y!=d[2]||shape.height-1-shape.y!=d[3]||shape.depth!=d[4]+2))
                throw new IllegalStateException("Shell predicate inconsistent with pattern: "+id);
            return new Match(shape,b,result);
        }
    }
}
