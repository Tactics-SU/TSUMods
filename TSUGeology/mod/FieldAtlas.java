package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.BlockPos;

/** Each grid retains its own origin. Coverage is half-open on both axes. */
final class FieldAtlas {
    record Grid(int index,UUID ref,BlockPos origin,byte[] cells,BlockPos display){
        Grid(int index,UUID ref,BlockPos origin,byte[] cells){this(index,ref,origin,cells,origin);}
        boolean fine(){return cells.length==Detail.AREA*3;}
        int area(){return cells.length/3;}
        boolean known(int mode,int i){return fine()?Detail.known(cells,mode,i):Archive.known(cells,mode,i);}
        int cell(double x,double z){
            if(fine()){
                int a=(int)Math.floor((x-origin.getX()+16)/32)+Detail.SIDE/2;
                int b=(int)Math.floor((z-origin.getZ()+16)/32)+Detail.SIDE/2;
                return a<0||b<0||a>=Detail.SIDE||b>=Detail.SIDE?-1:b*Detail.SIDE+a;
            }
            int col=(int)Math.floor((x-display.getX())/128)+16,row=(int)Math.floor((z-display.getZ())/128)+16;
            return col<0||row<0||col>=32||row>=32?-1:row*32+col;
        }
    }
    // Overview only: align neighbouring instruments if the offset is at most one GUI
    // pixel per axis. Never shift the stored origin, the encoded course or its destination.
    static void align(List<Grid> grids,double scale){
        double limit=Math.min(8,1/scale);
        if(limit<1)return;
        for(int i=1;i<grids.size();i++){
            Grid grid=grids.get(i);if(grid.fine())continue;
            for(int j=0;j<i;j++){
                if(grids.get(j).fine())continue;
                var anchor=grids.get(j).display;
                if(Math.abs(anchor.getX()-grid.origin.getX())<=limit&&Math.abs(anchor.getZ()-grid.origin.getZ())<=limit){
                    grids.set(i,new Grid(grid.index,grid.ref,grid.origin,grid.cells,anchor));break;
                }
            }
        }
    }
    record Sample(Grid grid,int cell,int method){
        int half(){return grid.fine()?16:64;}
        int drawX(){return grid.fine()?x():grid.display.getX()+Scan.dx(cell);}
        int drawZ(){return grid.fine()?z():grid.display.getZ()+Scan.dz(cell);}
        int x(){return grid.origin.getX()+(grid.fine()?Detail.x(cell):Scan.dx(cell));}
        int z(){return grid.origin.getZ()+(grid.fine()?Detail.z(cell):Scan.dz(cell));}
        int value(){return grid.cells[method*grid.area()+cell];}
        int encoded(){return grid.fine()?Archive.LIMIT*1024+grid.index*Detail.AREA+cell:grid.index*1024+cell;}
        // Rotate observed channels across both scales. Within the selected channel a
        // 32 m observation supersedes its coarse estimate (including measured zero).
        int rank(int top){
            int weight=Math.abs(value());
            int priority=weight==0&&!grid.fine()?0:3-Math.floorMod(method-top,3);
            return (priority*202+(grid.fine()?101:0)+weight)*Archive.LIMIT+Archive.LIMIT-1-grid.index;
        }
    }
    final List<Grid> grids;
    final List<Sample> samples=new ArrayList<>();
    final int mode,top;
    private final int active;
    private final FieldAtlas[] frames;
    private static int activeMethods(List<Grid> grids){
        int mask=0;
        for(var grid:grids)for(int m=0;m<3;m++)if((mask&(1<<m))==0){
            for(int i=m*grid.area();i<(m+1)*grid.area();i++)if(grid.cells[i]!=Byte.MIN_VALUE&&grid.cells[i]!=0){mask|=1<<m;break;}
        }
        return mask;
    }
    FieldAtlas(List<Grid> grids,int mode){
        this(List.copyOf(grids),mode,mode==3?activeMethods(grids):0,mode==3?0:mode,new FieldAtlas[3]);
    }
    private FieldAtlas(List<Grid> grids,int mode,int active,int top,FieldAtlas[] frames){
        this.grids=grids;this.mode=mode;this.active=active;this.top=top;this.frames=frames;frames[top]=this;
        for(var grid:grids)for(int cell=0;cell<grid.area();cell++)if(grid.known(mode,cell))
            samples.add(sample(grid,cell,mode));
        samples.sort(Comparator.comparingInt(s->s.rank(top)));
    }
    // One priority for the entire map, skipping methods with no anomaly on any sheet.
    // Immutable views keep the last rendered GP frame stable until the next render.
    FieldAtlas frame(long nanos){
        if(active==0)return this;
        int slot=Math.floorMod(Math.floorDiv(nanos,1_000_000_000L),Integer.bitCount(active));
        int mask=active;
        while(slot-->0)mask&=mask-1;
        int m=Integer.numberOfTrailingZeros(mask);
        return frames[m]!=null?frames[m]:new FieldAtlas(grids,mode,active,m,frames);
    }
    boolean cycling(){return Integer.bitCount(active)>1;}
    private Sample sample(Grid grid,int cell,int layer){
        if(layer!=3)return new Sample(grid,cell,layer);
        int zero=-1;
        for(int k=0;k<3;k++){
            int m=(top+k)%3;byte v=grid.cells[m*grid.area()+cell];
            if(v==Byte.MIN_VALUE)continue;
            if(v!=0)return new Sample(grid,cell,m);
            if(zero<0)zero=m;
        }
        return new Sample(grid,cell,zero);
    }
    Sample pick(double x,double z,int layer){
        Sample best=null;
        for(var grid:grids){
            int i=grid.cell(x,z);if(!grid.known(layer,i))continue;
            var s=sample(grid,i,layer);
            if(best==null||s.rank(top)>best.rank(top))best=s;
        }
        return best;
    }
    StationNet.Action course(double x,double z){
        var hit=pick(x,z,mode);return hit==null?null:new StationNet.Action(5,hit.encoded(),hit.grid.ref);
    }
}
