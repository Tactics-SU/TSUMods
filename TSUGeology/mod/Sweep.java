package tsu.geology.mod;

import java.util.*;
import net.minecraft.nbt.CompoundTag;

/** Canonical bit = even-layer arc index, independent of the installed tool. */
final class Sweep {
    record Lane(int number,double reach){}
    static double axis(int radius,int x,int z){
        double step=Math.PI/Math.ceil(Math.PI*radius/3);
        return (Math.floor((Math.atan2(x,z)+Math.PI/2)/step)+.5)*step-Math.PI/2;
    }
    private record Fan(int[] order,Lane[] lanes){}
    private static final Fan[] fans=new Fan[Pit.MAX+1];
    static {
        for(int r=2;r<=Pit.MAX;r++){
            int n=Pit.area(r),count=(int)Math.ceil(Math.PI*r/3);
            double angle=Math.PI/count;
            Lane[] lanes=new Lane[n];Integer[] ids=new Integer[n];
            for(int i=0;i<n;i++){
                var c=Pit.cell(r,0,i);ids[i]=i;
                int lane=(int)((c.angle()+Math.PI/2)/angle);
                double axis=(lane+.5)*angle-Math.PI/2;
                // No centre more than 1.5 m from the radial cutting line.
                lanes[i]=new Lane(lane,c.right()*Math.sin(axis)+c.forward()*Math.cos(axis));
            }
            Arrays.sort(ids,Comparator.<Integer>comparingInt(i->lanes[i].number).thenComparingDouble(i->-lanes[i].reach));
            fans[r]=new Fan(Arrays.stream(ids).mapToInt(Integer::intValue).toArray(),lanes);
        }
    }
    private final BitSet done=new BitSet();
    private int fanIndex,locked=-1;
    private boolean invalid;
    boolean valid(){return !invalid;}
    int next(int r,int layer,boolean bucket){
        if(invalid)return 0; // menu placeholder only; never mine with an inconsistent layer
        if(locked>=0)return locked;
        if(!bucket)return layer%2==0?done.nextClearBit(0):done.previousClearBit(Pit.area(r)-1);
        int[] order=fans[r].order;
        while(done.get(order[fanIndex]))fanIndex++;
        return order[fanIndex];
    }
    static int fanId(int r,int index){return fans[r].order[index];}
    static Lane lane(int r,int id){return fans[r].lanes[id];}
    void lock(int id){locked=id;}
    void mark(int id){done.set(id);locked=-1;}
    void clear(){done.clear();fanIndex=0;locked=-1;invalid=false;}
    void save(CompoundTag t){t.putLongArray("worked",done.toLongArray());t.putInt("pendingCell",locked);}
    void load(CompoundTag t,int r,int layer,int index){
        clear();int n=Pit.area(r);
        if(!t.contains("worked")){
            if(layer%2==0)done.set(0,index);else done.set(n-index,n);
            return;
        }
        done.or(BitSet.valueOf(t.getLongArray("worked")));
        invalid=done.length()>n||done.cardinality()!=index;
        int id=t.getInt("pendingCell");if(id>=0&&id<n&&!done.get(id))locked=id;
    }
}
