package su.tactics.tsupollution.observe;

import java.util.*;
import it.unimi.dsi.fastutil.longs.*;
import su.tactics.tsupollution.Ecology;
import su.tactics.tsupollution.Pollution;
import su.tactics.tsupollution.observe.Meter.Source;

/** Transient, per dimension. Never enumerates world chunks or emits positions. */
final class Survey implements Pollution.Absorption {
    static final int IDS=128, TOP=3, CELLS=8192, PROFILES=4096;
    private static long key(int x,int z) { return ((long)x<<32) | (z&0xffffffffL); }
    private static final class Count {
        double dose;
        long events, units;
        void add(double d,long n,long u) { dose+=d; events+=n; units+=u; }
        String text() { return String.format(Locale.ROOT,"%.5f/%d/%d",dose,events,units); }
    }
    private static final class Rank {
        final Map<Object,Count> bins=new HashMap<>();
        final Count unknown=new Count(), overflow=new Count();
        void add(Object id,double dose,long units) {
            Count count=id==null ? unknown : bins.get(id);
            if(count==null) {
                if(bins.size()==IDS) count=overflow;
                else { count=new Count(); bins.put(id,count); }
            }
            count.add(dose,1,units);
        }
        String text() {
            var sorted=new ArrayList<>(bins.entrySet());
            sorted.sort(Comparator.<Map.Entry<Object,Count>>comparingDouble(e->e.getValue().dose)
                    .reversed().thenComparing(e->e.getKey().toString()));
            Count other=new Count();
            other.add(overflow.dose,overflow.events,overflow.units);
            var result=new StringJoiner(",");
            for(int i=0;i<sorted.size();i++) {
                var entry=sorted.get(i);
                var c=entry.getValue();
                String id=entry.getKey().toString();
                if(i<TOP && id.length()<=128 && id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) result.add(id+"="+c.text());
                else other.add(c.dose,c.events,c.units);
            }
            if(unknown.events>0) result.add("unknown="+unknown.text());
            if(other.events>0) result.add("other="+other.text());
            if(overflow.events>0) result.add("capped=true");
            return result.toString();
        }
    }
    private final EnumMap<Source,Rank> machines=new EnumMap<>(Source.class),recipes=new EnumMap<>(Source.class);
    private final LongOpenHashSet hot=new LongOpenHashSet();
    private final Long2ObjectLinkedOpenHashMap<Ecology.Cover> covers=new Long2ObjectLinkedOpenHashMap<>();
    private final Clouds clouds=new Clouds();
    private boolean partial, hotOverflow;
    private int steps, wet, wash, updates;
    private double raw, generated, local, stock, estimated, canopy, surface, unresolved, water, soil, paved;
    private String last="no complete survey";

    Survey(long tick) { partial=tick%Meter.PERIOD!=0; }
    String last() { return last; }
    void add(Source source,Object machine,Object recipe,double dose,long units,double unscaled,int x,int z) {
        if(source==Source.GENERATOR)generated+=unscaled; else raw+=unscaled;
        machines.computeIfAbsent(source,k->new Rank()).add(machine,dose,units);
        recipes.computeIfAbsent(source,k->new Rank()).add(recipe,dose,units);
        if(dose>0) outlet(x,z);
    }
    void outlet(int x,int z) {
        if(!hotOverflow && hot.add(key(x,z)) && hot.size()>CELLS) hotOverflow=true;
    }
    void cover(int x,int z,Ecology.Cover cover) {
        updates++;
        covers.putAndMoveToLast(key(x,z),cover);
        if(covers.size()>PROFILES) covers.removeFirst();
    }
    void weather(boolean raining,double rate) {
        steps++; if(raining) wet++; if(rate>0) wash++;
    }
    @Override public void record(int x,int z,Pollution.Profile profile,double removed,double fresh) {
        // Accounting convention only: charge fresh local mass first, then pre-existing stock.
        double now=Math.min(removed,fresh);
        local+=now; stock+=removed-now;
        if(profile.estimated()) { estimated+=removed; return; }
        var c=covers.get(key(x,z));
        if(c==null || profile.absorptionPerMinute()==0) { unresolved+=removed; return; }
        double leaves=removed*(ObserveRates.CANOPY*c.canopy()/256)/profile.absorptionPerMinute();
        canopy+=leaves; surface+=removed-leaves;
        double share=removed/(256*profile.absorptionPerMinute());
        water+=share*c.water()*ObserveRates.RATES.water();
        soil+=share*c.ground()*ObserveRates.RATES.ground();
        paved+=share*c.paved()*ObserveRates.RATES.paved();
    }
    static final class ObserveRates {
        static final double CANOPY=3;
        static final Ecology.Rates RATES=new Ecology.Rates(1.3,1,.4,CANOPY);
    }

    String close(Pollution field) {
        var out=new StringBuilder("t=").append(field.elapsed()).append(" partial=").append(partial);
        out.append(String.format(Locale.ROOT," raw_PE=%s groundFresh=%.5f groundStock=%.5f estimated=%.5f surface=%.5f canopy=%.5f unresolved=%.5f wet=%d wash=%d steps=%d refresh=%d",
                partial?"na":String.format(Locale.ROOT,"%.5f",raw/4),local,stock,estimated,surface,canopy,unresolved,wet,wash,steps,updates));
        out.append(String.format(Locale.ROOT," water=%.5f soil=%.5f paved=%.5f",water,soil,paved));
        out.append(" generator_PE=").append(partial?"na":String.format(Locale.ROOT,"%.5f",generated/4));
        for(var e:machines.entrySet()) {
            out.append(' ').append(e.getKey()).append(".types=").append(e.getValue().text());
            var rank=recipes.get(e.getKey());
            out.append(' ').append(e.getKey()).append(e.getKey()==Source.BURN?".fuels=":".recipes=").append(rank.text());
        }
        last=out.append(' ').append(shape(field)).append(" damaged=").append(field.damagedCells()).toString();
        machines.clear(); recipes.clear(); hot.clear(); hotOverflow=false; partial=false;
        steps=wet=wash=updates=0;
        generated=raw=local=stock=estimated=surface=canopy=unresolved=water=soil=paved=0;
        return last;
    }
    private String shape(Pollution field) {
        if(field.storage().cells()>CELLS) return "shape=skipped:cells";
        int[] hist=new int[6], counts=new int[3], columns=new int[5];
        double[] rates=new double[3];
        clouds.cells.clear();
        field.visitCells((x,z,c)->{
            hist[c<1?0:c<5?1:c<15?2:c<30?3:c<60?4:5]++;
            if(c>=1) clouds.cells.put(key(x,z),c);
            var p=field.profile(x,z);
            counts[p.estimated()?0:1]++;
            var cover=p.estimated()?null:covers.get(key(x,z));
            if(cover!=null) {
                columns[0]++; columns[1]+=cover.water(); columns[2]+=cover.ground();
                columns[3]+=cover.paved(); columns[4]+=cover.canopy();
            }
            rates[0]+=p.absorptionPerMinute(); rates[1]+=p.rainExposure();
            rates[2]+=p.absorptionPerMinute()*field.efficiency(x,z);
            if(p.rainExposure()>0) counts[2]++;
        });
        String prefix=String.format(Locale.ROOT,"bins=%d,%d,%d,%d,%d,%d fallback=%d sampled=%d exposed=%d capacity=%.3f exposureSum=%.3f",
                hist[0],hist[1],hist[2],hist[3],hist[4],hist[5],counts[0],counts[1],counts[2],rates[0],rates[1]);
        prefix+=String.format(Locale.ROOT," effectiveCapacity=%.3f",rates[2]);
        prefix+=" covers="+columns[0]+" columns="+columns[1]+","+columns[2]+","+columns[3]+","+columns[4];
        if(hotOverflow) return prefix+" clouds=skipped:sources";
        return prefix+" "+clouds.measure(hot);
    }
    /** Flood from all active cells first. Then label components using the same adjacency. */
    private static final class Clouds {
        static final int[] DX={1,-1,0,0}, DZ={0,0,1,-1};
        record Component(int size,double peak,int front) {}
        final Long2DoubleOpenHashMap cells=new Long2DoubleOpenHashMap();
        final Long2IntOpenHashMap distance=new Long2IntOpenHashMap();
        final LongArrayFIFOQueue queue=new LongArrayFIFOQueue();
        final LongOpenHashSet seen=new LongOpenHashSet();
        static final Comparator<Component> ORDER=Comparator.comparingInt(Component::size)
                .thenComparingDouble(Component::peak).thenComparingInt(Component::front).reversed();
        static long neighbour(long p,int i) { return key((int)(p>>32)+DX[i],(int)p+DZ[i]); }
        String measure(LongSet hot) {
            distance.clear(); distance.defaultReturnValue(-1); seen.clear();
            for(var it=hot.iterator();it.hasNext();) {
                long p=it.nextLong();
                if(cells.containsKey(p)) { distance.put(p,0);queue.enqueue(p); }
            }
            while(!queue.isEmpty()) {
                long p=queue.dequeueLong(); int next=distance.get(p)+1;
                for(int i=0;i<4;i++) {
                    long n=neighbour(p,i);
                    if(cells.containsKey(n) && distance.putIfAbsent(n,next)==-1) queue.enqueue(n);
                }
            }
            var components=new ArrayList<Component>(TOP+1);
            int cooling=0, far=-1, total=0;
            for(var it=cells.keySet().iterator();it.hasNext();) {
                long seed=it.nextLong();
                if(!seen.add(seed)) continue;
                queue.enqueue(seed); int count=0, front=-1; double peak=0;
                while(!queue.isEmpty()) {
                    long p=queue.dequeueLong(); count++;
                    peak=Math.max(peak,cells.get(p)); front=Math.max(front,distance.get(p));
                    for(int i=0;i<4;i++) {
                        long n=neighbour(p,i);
                        if(cells.containsKey(n) && seen.add(n)) queue.enqueue(n);
                    }
                }
                if(front<0) cooling++;
                total++; far=Math.max(far,front);
                var item=new Component(count,peak,front);
                if(components.size()<TOP || ORDER.compare(item,components.getLast())<0) {
                    components.add(item); components.sort(ORDER);
                    if(components.size()>TOP) components.removeLast();
                }
            }
            var out=new StringBuilder("clouds=").append(total).append(" noSource=").append(cooling).append(" front=").append(far);
            for(int i=0;i<Math.min(TOP,components.size());i++) {
                var c=components.get(i);
                out.append(String.format(Locale.ROOT," c%d=%d/%.4f/%d",i+1,c.size,c.peak,c.front));
            }
            return out.toString();
        }
    }
}
