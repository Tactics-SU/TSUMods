package su.tactics.tsubiters.waves;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import static su.tactics.tsubiters.waves.FlatTerrain.Check;
import static su.tactics.tsubiters.waves.SurfaceSweep.Column;

/** One server dimension. Survey hints only: nothing here can authorize a MOVE.
 * Validate exact inputs on demand instead of relying on block event coverage or TTL. */
final class SurfaceCache {
    static final int LIMIT = 64;
    private record Sample(int y, Object[] states, Column column) {}
    private record Link(BlockPos from, BlockPos to, double half, double height) {}
    private record Edge(Column[] footprint, Check check) {}
    private static final class Tile {
        final Sample[] cells = new Sample[256];
        final LinkedHashMap<Link,Edge> links = new LinkedHashMap<>();
    }
    private final LinkedHashMap<Long,Tile> tiles = new LinkedHashMap<>(16,.75f,true);
    private long hits, misses, changed, reused, computed, evicted;
    private long hitNs, missNs, edgeHitNs, edgeMissNs, edgeEvicted;

    private static long key(int x,int z) { return ((long) z << 32) | Integer.toUnsignedLong(x); }
    private Tile tile(int x,int z) {
        var t = tiles.computeIfAbsent(key(x >> 4,z >> 4), k -> new Tile());
        if (tiles.size()>LIMIT) { tiles.pollFirstEntry(); evicted++; }
        return t;
    }
    void unload(int cx,int cz) {
        // A wide step can start in a neighboring chunk, including across a corner.
        for (int z=cz-1; z<=cz+1; z++) for (int x=cx-1; x<=cx+1; x++) {
            Tile t=tiles.get(key(x,z));
            if (t!=null) t.links.clear();
        }
        tiles.remove(key(cx,cz));
    }
    Map<String,Long> totals() {
        long columns=0, edges=0;
        for (var tile:tiles.values()) {
            for (var cell:tile.cells) if (cell!=null) columns++;
            edges+=tile.links.size();
        }
        var result=new LinkedHashMap<>(Map.of("tiles",(long)tiles.size(),"hits",hits,"misses",misses,"changed",changed,
                "edgeHits",reused,"edgeMisses",computed,"evicted",evicted));
        result.putAll(Map.of("columns",columns,"edges",edges,"edgeEvicted",edgeEvicted,
                "hitNs",hitNs,"missNs",missNs,"edgeHitNs",edgeHitNs,"edgeMissNs",edgeMissNs));
        return result;
    }

    private static boolean sameStates(Object[] a, Object[] b) {
        if (a.length!=b.length) return false;
        for (int i=0;i<a.length;i++) if (a[i]!=b[i]) return false;
        return true;
    }

    // Immutable, interned block states: compare identities, never a lossy fingerprint.
    Column read(int x,int z,int y,Object[] states,Supplier<Column> classify) {
        long start=System.nanoTime();
        var t=tile(x,z);
        int i=(z&15)*16+(x&15);
        Sample old=t.cells[i];
        if (old!=null && old.y==y && sameStates(old.states,states)) { hits++; hitNs+=System.nanoTime()-start; return old.column; }
        misses++;
        if (old!=null) changed++;
        Column c=classify.get();
        t.cells[i]=new Sample(y,states.clone(),c);
        missNs+=System.nanoTime()-start;
        return c;
    }

    /** Cardinal survey only. No entity collision context. Each new view revalidates the
     * whole swept footprint (including seams); a replaced Column is its own revision. */
    Check step(SurfaceSweep.Access view,BlockPos from,BlockPos to,double half,double height) {
        if (from.distManhattan(to)>2 || Math.abs(from.getX()-to.getX())+Math.abs(from.getZ()-to.getZ())!=1
                || !(half>0 && half<=1.5 && height>0 && height<=4)) throw new IllegalArgumentException("survey step");
        double x0=Math.min(from.getX(),to.getX())+.5-half, x1=Math.max(from.getX(),to.getX())+.5+half;
        double z0=Math.min(from.getZ(),to.getZ())+.5-half, z1=Math.max(from.getZ(),to.getZ())+.5+half;
        if (!view.border(x0,z0,x1,z1)) return Check.BORDER;
        long start=System.nanoTime();
        var t=tile(from.getX(),from.getZ());
        var link=new Link(from.immutable(),to.immutable(),half,height);
        Edge old=t.links.get(link);
        int left=(int)Math.floor(x0), north=(int)Math.floor(z0);
        Column[] cells=new Column[((int)Math.ceil(x1)-left)*((int)Math.ceil(z1)-north)];
        int i=0;
        boolean same=old!=null;
        for (int z=north;z<z1;z++) for (int x=left;x<x1;x++) {
            Column col=view.column(x,z);
            if (col.check()!=Check.OK && col.check()!=Check.BLOCKED) {
                t.links.remove(link);
                return view.direct(from,to,half,height);
            }
            if (same && old.footprint[i]!=col) same=false;
            cells[i++]=col;
        }
        if (same) { reused++; edgeHitNs+=System.nanoTime()-start; return old.check; }
        computed++;
        Check c=view.direct(from,to,half,height);
        if (c==Check.OK || c==Check.BLOCKED || c==Check.HEIGHT) {
            t.links.put(link,new Edge(cells,c));
            if (t.links.size()>1024) { t.links.pollFirstEntry(); edgeEvicted++; }
        }
        edgeMissNs+=System.nanoTime()-start;
        return c;
    }
}
