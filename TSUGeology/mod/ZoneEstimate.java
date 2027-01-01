package tsu.geology.mod;

import java.util.*;
import net.minecraft.core.BlockPos;
import tsu.geology.mod.api.*;
import static tsu.geology.mod.api.ExcavationPlan.Status.*;

/** Observation-only estimator. It has no player, level, terrain, ore registry or generator. */
final class ZoneEstimate {
    private static final int LOW=-64,LINK=64;
    private record Point(int x,int z) implements Comparable<Point>{
        public int compareTo(Point p){int c=Integer.compare(x,p.x);return c!=0?c:Integer.compare(z,p.z);}
        long distance2(Point p){long dx=x-p.x,dz=z-p.z;return dx*dx+dz*dz;}
    }
    private static final class Column {
        final BitSet observed=new BitSet();
        final Map<String,BitSet> ore=new TreeMap<>();
        void add(CoreSample core){
            int top=core.collar().getY()-LOW;
            for(var band:core.intervals()){
                int a=top-band.to(),b=top-band.from()+1;
                if(!band.material().equals(Bore.LOST))observed.set(a,b);
                if(band.material().startsWith("+"))ore.computeIfAbsent(band.material(),k->new BitSet()).set(a,b);
            }
        }
        boolean compatible(Column other){
            for(var e:ore.entrySet()){
                var right=other.ore.get(e.getKey());
                if(right!=null&&e.getValue().intersects(right))return true;
            }
            return false;
        }
        BitSet common(Column other){
            var both=new BitSet();
            for(var e:ore.entrySet()){
                var right=other.ore.get(e.getKey());if(right==null)continue;
                var same=(BitSet)e.getValue().clone();same.and(right);both.or(same);
            }
            return both;
        }
    }
    private final NavigableMap<Point,Column> columns=new TreeMap<>();
    private final Map<BlockPos,Integer> peaks=new HashMap<>();
    private final Set<ExcavationZone> zones=new HashSet<>();
    // Avoid runaway expansion from malformed or pathologically fragmented observations.
    // Fail the whole request, never truncate to the consumer's document size.
    private static final int MAX_OUTPUT=16384;
    private boolean overflow;

    /** Local extrema per signed method. A measured detail centre supersedes its coarse value. */
    void observe(BlockPos origin,byte[] overview,byte[] fine){
        if(overflow)return;
        byte[] strength=new byte[2048];int[] node=new int[2048];
        for(int m=0;m<3;m++){
            Arrays.fill(strength,(byte)0);Arrays.fill(node,-1);
            for(int i=0;i<1024;i++){
                int value=overview[1024*m+i];
                if(fine!=null&&Detail.allowed(i)&&fine[m*Detail.AREA+Detail.node(i,12)]!=Byte.MIN_VALUE){
                    // Pick the two signs independently before testing for a local maximum:
                    // a coarse zero can surround a nonzero measured 32 m peak.
                    for(int k=0;k<25;k++){
                        int j=Detail.node(i,k);if(!Detail.inside(j))continue;
                        int v=fine[m*Detail.AREA+j];if(v==Byte.MIN_VALUE||v==0)continue;
                        int slot=v<0?1024+i:i;
                        if(Math.abs(v)>strength[slot]||Math.abs(v)==strength[slot]&&distance(i,j)<distance(i,node[slot])){
                            strength[slot]=(byte)Math.abs(v);node[slot]=j;
                        }
                    }
                }else if(value!=Byte.MIN_VALUE&&value!=0)strength[value<0?1024+i:i]=(byte)Math.abs(value);
            }
            for(int slot=0;slot<strength.length;slot++){
                int i=slot%1024,j=node[slot];
                if(strength[slot]==0||!peak(strength,slot-i,i,strength[slot]))continue;
                int x=j<0?Scan.dx(i):Detail.x(j),z=j<0?Scan.dz(i):Detail.z(j);
                peaks.merge(origin.offset(x,0,z),j<0?16:8,Math::min);
                if(peaks.size()>MAX_OUTPUT){overflow=true;return;}
            }
        }
    }
    private static int distance(int i,int node){
        int x=Scan.dx(i)-Detail.x(node),z=Scan.dz(i)-Detail.z(node);return x*x+z*z;
    }
    private static boolean peak(byte[] data,int offset,int i,int value){
        int x=i%32,z=i/32;
        for(int v=Math.max(0,z-1);v<=Math.min(31,z+1);v++)for(int u=Math.max(0,x-1);u<=Math.min(31,x+1);u++){
            int j=v*32+u,w=data[offset+j];
            if(w>value||w==value&&j<i)return false;
        }
        return true;
    }
    ExcavationPlan plan(Collection<CoreSample> wells){
        for(var c:wells)columns.computeIfAbsent(new Point(c.collar().getX(),c.collar().getZ()),k->new Column()).add(c);
        for(var e:columns.entrySet()){
            var p=e.getKey();var column=e.getValue();
            if(column.ore.isEmpty())continue;
            for(var bits:column.ore.values())runs(p,p,bits,3);
            if(overflow)break;
            bridge(p,column);
        }
        for(var e:peaks.entrySet()){
            if(overflow)break;
            var p=e.getKey();int r=e.getValue();
            // A shallow trial window below the instrument datum. Not a depth inversion.
            int lo=Math.max(LOW,p.getY()-32),hi=p.getY()-9;
            if(lo<=hi)box(p.getX()-r,p.getZ()-r,p.getX()+r,p.getZ()+r,lo,hi,1);
        }
        if(overflow)return new ExcavationPlan(UNAVAILABLE,List.of());
        var ordered=new ArrayList<>(zones);
        ordered.sort(Comparator.comparingInt(ExcavationZone::priority).reversed().thenComparing(ExcavationZone::min).thenComparing(ExcavationZone::max));
        return new ExcavationPlan(ordered.isEmpty()?EMPTY:OK,ordered);
    }
    // Only the nearest compatible neighbour. Do not extrapolate a hidden slope or
    // join different materials. A staircase avoids claiming a whole diagonal rectangle.
    private void bridge(Point a,Column column){
        Point b=null;long best=(long)LINK*LINK+1;
        for(var e:range(a.x-LINK,a.x+LINK).entrySet()){
            var p=e.getKey();if(e.getValue().ore.isEmpty())continue;
            long d=a.distance2(p);if(d>0&&d<best&&column.compatible(e.getValue())){best=d;b=p;}
        }
        if(b==null)return;
        var shared=column.common(columns.get(b));if(shared.isEmpty())return;
        int dx=b.x-a.x,dz=b.z-a.z,n=Math.ceilDiv(Math.max(Math.abs(dx),Math.abs(dz)),8);
        Point prev=a;
        for(int i=1;i<=n;i++){
            var end=new Point(a.x+(int)Math.round((double)dx*i/n),a.z+(int)Math.round((double)dz*i/n));
            runs(prev,end,shared,2);prev=end;
        }
    }
    private NavigableMap<Point,Column> range(int x1,int x2){
        return columns.subMap(new Point(x1,Integer.MIN_VALUE),true,new Point(x2,Integer.MAX_VALUE),true);
    }
    private void runs(Point a,Point b,BitSet bits,int priority){
        for(int i=bits.nextSetBit(0);i>=0&&!overflow;){
            int end=bits.nextClearBit(i);
            box(Math.min(a.x,b.x),Math.min(a.z,b.z),Math.max(a.x,b.x),Math.max(a.z,b.z),LOW+i,LOW+end-1,priority);
            i=bits.nextSetBit(end);
        }
    }
    /** Subtract only actually logged intervals on their own X/Z. Split into disjoint
     * x slabs, then z strips and finally the unknown vertical gaps on the line. */
    private void box(int x1,int z1,int x2,int z2,int lo,int hi,int priority){
        if(priority==3){emit(x1,z1,x2,z2,lo,hi,priority);return;}
        int row=x1,strip=z1;
        for(var e:range(x1,x2).entrySet()){
            if(overflow)return;
            var p=e.getKey();if(p.z<z1||p.z>z2)continue;
            var known=e.getValue().observed;int first=known.nextSetBit(lo-LOW);
            if(first<0||first>hi-LOW)continue;
            if(p.x!=row){
                if(strip!=z1){emit(row,strip,row,z2,lo,hi,priority);row++;}
                emit(row,z1,p.x-1,z2,lo,hi,priority);row=p.x;strip=z1;
            }
            emit(row,strip,row,p.z-1,lo,hi,priority);strip=p.z+1;
            for(int y=known.nextClearBit(lo-LOW);y<=hi-LOW;){
                int next=known.nextSetBit(y);
                emit(row,p.z,row,p.z,y+LOW,next<0?hi:Math.min(hi,next+LOW-1),priority);
                if(next<0)break;
                y=known.nextClearBit(next);
            }
        }
        if(strip!=z1){emit(row,strip,row,z2,lo,hi,priority);row++;}
        emit(row,z1,x2,z2,lo,hi,priority);
    }
    private void emit(int x1,int z1,int x2,int z2,int lo,int hi,int priority){
        if(x1>x2||z1>z2||lo>hi||overflow)return;
        zones.add(new ExcavationZone(new BlockPos(x1,lo,z1),new BlockPos(x2,hi,z2),priority));
        overflow=zones.size()>MAX_OUTPUT;
    }
}
