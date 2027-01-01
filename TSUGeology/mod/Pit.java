package tsu.geology.mod;

import java.util.*;

/** Local coordinates relative to the shore: right, forward. No terrain lookup. */
final class Pit {
    static final int MIN=4,MAX=32,CLEAR_ABOVE=12;
    // Depth 0 is the first design layer below the anchor. Negative depths clear overhead.
    static int firstDepth(int anchorY){return -Math.min(CLEAR_ABOVE+1,320-anchorY);}
    static boolean clearanceLocked(net.minecraft.nbt.CompoundTag t){
        if(t.contains("clearanceStarted"))return t.getBoolean("clearanceStarted");
        // Pre-0.21.1: even an empty first cut may already be awaiting FE, output or a tool.
        return t.getBoolean("run")||t.getInt("phase")!=0||t.contains("pendingCell")&&t.getInt("pendingCell")>=0;
    }
    record Cell(int right,int forward){
        int ring(){return (int)Math.ceil(Math.hypot(right,forward));}
        double angle(){return Math.atan2(right,forward);}
        int x(int dx,int dz){return forward*dx-right*dz;}
        int z(int dx,int dz){return forward*dz+right*dx;}
    }
    private static final List<Cell> path;
    private static final int[] ends=new int[MAX+1];
    static {
        var cells=new ArrayList<Cell>();
        for(int v=1;v<=MAX;v++)for(int u=-MAX;u<=MAX;u++){
            var c=new Cell(u,v);if(c.ring()<=MAX)cells.add(c);
        }
        cells.sort(Comparator.comparingInt(Cell::ring).thenComparingDouble(c->c.angle()*(c.ring()%2==0?1:-1)));
        path=List.copyOf(cells);
        for(int i=0;i<path.size();i++)ends[path.get(i).ring()]=i+1;
    }
    static int parse(String text){
        if(text.length()>=12)return Integer.MIN_VALUE;
        try{return Integer.parseInt(text.replace('−','-'));}catch(NumberFormatException e){return Integer.MIN_VALUE;}
    }
    static boolean valid(int upper,int lower,int floor,int topY,int nextY){
        return upper>=MIN&&upper<=MAX&&lower>=2&&lower<=upper&&floor>=-64&&floor<=nextY&&nextY<=topY&&topY<=319;
    }
    static Shape restore(net.minecraft.nbt.CompoundTag tag,int upper,int layers){
        if(tag.contains("designLayers"))return new Shape(upper,Math.clamp(tag.getInt("bottomRadius"),2,upper),Math.clamp(tag.getInt("designLayers"),0,384));
        if(tag.getInt("layer")>0||tag.getInt("index")>0)return new Shape(upper,Math.max(MIN,upper-Math.max(0,layers-1)/8),0);
        return new Shape(upper,upper/2,Math.clamp(layers,1,384));
    }
    /** Height is the initial design, locked on the first step. Zero preserves a 0.17.0 cursor. */
    record Shape(int upper,int lower,int height){
        Shape {
            if(upper<MIN||upper>MAX||lower<2||lower>upper||height<0||height>384)throw new IllegalArgumentException("pit profile");
        }
        int radius(int layer){
            if(layer<0)return upper;
            if(height==0)return Math.max(MIN,upper-layer/8);
            if(layer==0||upper==lower)return upper;
            if(layer>=height-1)return lower;
            // Spread the available rings over benches of roughly equal height.
            int bands=Math.min(upper-lower+1,Math.max(2,(height+1)/2));
            int band=layer*bands/height;
            return upper-((upper-lower)*band+(bands-1)/2)/(bands-1);
        }
        int size(int layer){return ends[radius(layer)];}
        int volume(int layers){
            int sum=0;for(int i=0;i<layers;i++)sum+=size(i);return sum;
        }
        Cell at(int layer,int index){return cell(radius(layer),layer,index);}
    }
    static int area(int r){return ends[r];}
    record Arc(double angle,double reach){}
    private static final Map<Cell,Arc> arcs=new HashMap<>();
    static {
        for(int r=1;r<=MAX;r++){
            int first=area(r-1),count=area(r)-first;
            for(int i=0;i<count;i++){
                double angle=((i+.5)/count-.5)*Math.PI*(r%2==0?1:-1);
                arcs.put(path.get(first+i),new Arc(angle,Math.max(1,r-.5)));
            }
        }
    }
    static Arc arc(int x,int z){return arcs.getOrDefault(new Cell(x,z),new Arc(0,1));}
    static Cell cell(int r,int layer,int index){
        int n=area(r);Objects.checkIndex(index,n);
        return path.get(layer%2==0?index:n-1-index);
    }
}
