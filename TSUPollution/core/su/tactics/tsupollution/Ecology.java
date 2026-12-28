package su.tactics.tsupollution;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Optional;

/** A bounded, deduplicated refresh queue. The provider may only inspect already available data. */
public final class Ecology {
    /** Ground layers are exclusive; canopy is a separate projection, counted once per column. */
    public record Cover(int water, int ground, int paved, int canopy, double rainExposure) {
        public Cover {
            if (water < 0 || ground < 0 || paved < 0 || (long) water + ground + paved != 256
                    || canopy < 0 || canopy > 256 || Emission.nonnegative(rainExposure) > 1)
                throw new IllegalArgumentException("invalid column counts");
        }
    }
    /** Rates for a completely covered chunk, in units/min. Values are an input, not a balance preset. */
    public record Rates(double water, double ground, double paved, double canopy) {
        public Rates {
            Emission.nonnegative(water); Emission.nonnegative(ground);
            Emission.nonnegative(paved); Emission.nonnegative(canopy);
        }
        public double absorption(Cover c) {
            return (water*c.water + ground*c.ground + paved*c.paved + canopy*c.canopy)/256;
        }
    }
    @FunctionalInterface public interface Provider { Optional<Cover> available(int chunkX, int chunkZ); }

    private final Pollution world;
    private final long refreshTicks;
    private final Rates rates;
    private final int budget;
    private final ArrayDeque<Long> queue = new ArrayDeque<>();
    private final HashSet<Long> queued = new HashSet<>();
    private long servedAt = -1;

    public Ecology(Pollution world, Rates rates, long refreshTicks, int budget) {
        if (refreshTicks <= 0 || budget <= 0) throw new IllegalArgumentException("refresh settings");
        this.world = java.util.Objects.requireNonNull(world);
        this.rates = java.util.Objects.requireNonNull(rates);
        this.refreshTicks = refreshTicks;
        this.budget = budget;
    }
    /** Caller offers relevant chunks periodically or when they become available. No world scan. */
    public void request(int x, int z) {
        var profile = world.profile(x,z);
        if (!profile.estimated() && world.elapsed()-profile.sampledAt() < refreshTicks) return;
        long k = Field.key(x,z);
        if (queued.add(k)) queue.addLast(k);
    }
    // Rotate over the active field once per minute. Offer at most one spare probe per tick.
    private long[] frontier;
    private int skip, seen, next, end;
    public void offerFrontier() {
        if(world.elapsed()%1200==0) {
            if(frontier==null) frontier=new long[1200];
            if(skip>=world.storage().cells()) skip=0;
            seen=next=end=0;
            world.visitCells((x,z,c)->{
                if(seen++>=skip && end<frontier.length) frontier[end++]=Field.key(x,z);
            });
            skip+=end;
        }
        if(queue.isEmpty() && next<end) {
            long k=frontier[next++];
            if(world.concentration(Field.x(k),Field.z(k))>0) request(Field.x(k),Field.z(k));
        }
    }
    public int refresh(Provider provider) {
        if (servedAt == world.elapsed()) return 0;
        servedAt = world.elapsed();
        int updated = 0;
        for (int i=0; i<budget && !queue.isEmpty(); i++) {
            long key = queue.removeFirst();
            queued.remove(key);
            int x = Field.x(key), z = Field.z(key);
            var sample = provider.available(x,z);
            if (sample.isEmpty()) continue; // retain the previous profile; re-offer on availability
            world.sample(x,z,rates.absorption(sample.get()),sample.get().rainExposure());
            updated++;
        }
        return updated;
    }
}
