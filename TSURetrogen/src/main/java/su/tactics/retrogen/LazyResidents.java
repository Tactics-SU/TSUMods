package su.tactics.retrogen;

import java.util.HashMap;
import java.util.TreeMap;

/** An index of currently resident coordinate ids, not a work backlog. Memory follows the
 * live chunk count (including before approval), never the number of historical load events.
 * A cursor can catch up after queue saturation without dropping events, copying this map
 * at start/resume, or looping over the entire old-chunk index on every tick. */
final class LazyResidents {
    record Visit(long epoch,long key) {}
    private long serial;
    private final HashMap<Long,Long> byCoord=new HashMap<>();
    private final TreeMap<Long,Long> bySerial=new TreeMap<>();
    synchronized void loaded(long key) {
        if (byCoord.containsKey(key)) return;
        long id=serial=Math.incrementExact(serial); byCoord.put(key,id); bySerial.put(id,key);
    }
    synchronized void unloaded(long key) {
        Long epoch=byCoord.remove(key); if(epoch!=null) bySerial.remove(epoch);
    }
    synchronized Visit after(long cursor) {
        var e=bySerial.higherEntry(cursor); return e==null?null:new Visit(e.getKey(),e.getValue());
    }
    synchronized boolean current(Visit v) { return byCoord.getOrDefault(v.key,0L)==v.epoch; }
    synchronized int size() { return byCoord.size(); }
}
