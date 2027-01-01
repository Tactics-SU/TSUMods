package su.tactics.engineering;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.*;

record Span(BlockPos a, BlockPos b, List<Vec3> points, Set<BlockPos> corridor, int cost) {
    static Span between(Socket x,Socket y) {
        if(x==null || y==null || x==y)return null;
        if(x.getBlockPos().compareTo(y.getBlockPos())>0)return between(y,x);
        return x.spanTo(y);
    }
    static Span compute(Socket x,Socket y){
        var start=x.tip();
        var end=y.tip();
        double length=start.distanceTo(end);
        if(length>24 || length==0)return null;
        var points=new ArrayList<Vec3>();
        var cells=new LinkedHashSet<BlockPos>();
        int steps=(int)Math.ceil(length*8);
        double sag=Math.min(1,start.subtract(end).horizontalDistance()/20);
        double total=0;
        var previous=start;
        points.add(start);
        for(int i=1;i<=steps;i++){
            double t=(double)i/steps;
            var p=start.lerp(end,t).add(0,-4*sag*t*(1-t),0);
            total+=previous.distanceTo(p);
            points.add(p);
            var box=new AABB(previous,p).inflate(.024);
            for(var at:BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY,box.minZ),
                    BlockPos.containing(box.maxX,box.maxY,box.maxZ)))cells.add(at.immutable());
            previous=p;
        }
        cells.add(x.getBlockPos());
        cells.add(y.getBlockPos());
        return new Span(x.getBlockPos(),y.getBlockPos(),List.copyOf(points),Collections.unmodifiableSet(cells),(int)Math.ceil(total-1e-8));
    }
    static boolean loaded(Level l,BlockPos p){
        return l.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4)!=null;
    }
    static Socket socket(Level l,BlockPos p){
        return loaded(l,p) && l.getBlockEntity(p) instanceof Socket s && !s.isRemoved()?s:null;
    }
    boolean clear(Level l){return obstruction(l,false)==null;}
    BlockPos obstruction(Level l,boolean ticking){
        for(var p:corridor){
            var chunk=l.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
            if(chunk==null || l.isOutsideBuildHeight(p) || ticking && !l.shouldTickBlocksAt(p))return p;
            if(!p.equals(a)&&!p.equals(b)&&!chunk.getBlockState(p).isAir())return p;
        }
        return null;
    }
}
