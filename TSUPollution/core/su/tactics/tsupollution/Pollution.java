package su.tactics.tsupollution;

import java.io.*;
import java.util.*;
import java.util.zip.CRC32C;

import static su.tactics.tsupollution.Emission.nonnegative;

/** Single-threaded world for one dimension. Submit inputs before tick(); no wall clock. */
public final class Pollution {
    public record Settings(int accumulationTicks, int spreadTicks, int pageSize, double threshold,
                           double diffusion, double halfLifeSeconds, double defaultAbsorption,
                           double cutoff, boolean spreadUnloaded) {
        public Settings {
            if (accumulationTicks < 1 || spreadTicks < 1 || spreadTicks % accumulationTicks != 0
                    || (pageSize != 8 && pageSize != 16 && pageSize != 32)
                    || !(halfLifeSeconds > 0) || !Double.isFinite(halfLifeSeconds))
                throw new IllegalArgumentException("invalid simulation settings");
            nonnegative(threshold); nonnegative(diffusion); nonnegative(defaultAbsorption); nonnegative(cutoff);
            if (4 * diffusion * (spreadTicks / 20.) > 1) throw new IllegalArgumentException("unstable diffusion");
        }
        public static Settings defaults() { return new Settings(20,40,8,15,.02,600,1,1e-10,true); }
    }
    /** Velocity towards +X (east), +Z (south), in chunks/second. Rain removal rate per second. */
    public record Weather(double east, double south, double rain) {
        public static final Weather CALM = new Weather(0,0,0);
        public Weather {
            if (!Double.isFinite(east) || !Double.isFinite(south)) throw new IllegalArgumentException("wind");
            nonnegative(rain);
        }
    }
    public record Profile(double absorptionPerMinute, double rainExposure, long sampledAt, boolean estimated) {
        public Profile {
            nonnegative(absorptionPerMinute);
            if (nonnegative(rainExposure) > 1 || sampledAt < 0) throw new IllegalArgumentException("profile");
        }
    }
    public record Balance(long tick, double before, double emitted, double environment, double decay,
                          double rain, double consumed, double discarded, double after) {
        public double error() { return before + emitted - environment - decay - rain - consumed - discarded - after; }
    }
    public record Storage(int cells, int pages, int allocatedPages, long fieldArrayBytes) {}
    private record Sink(long id, double perMinute) {}
    private static final class Demand {
        final TreeMap<Long, Double> rates = new TreeMap<>();
        double sum;
        void put(Sink s) {
            if (s.id < 0 || nonnegative(s.perMinute) == 0 || rates.containsKey(s.id))
                throw new IllegalArgumentException("invalid or duplicate sink in chunk");
            sum = nonnegative(sum + s.perMinute);
            rates.put(s.id, s.perMinute);
        }
    }

    private final String dimension;
    private Settings settings;
    private Depletion damage;
    private final Profile fallback;
    private final Hotspots hotspots;
    private final TreeMap<Long,Profile> profiles = new TreeMap<>();
    private final TreeSet<Long> loaded = new TreeSet<>();
    private final TreeMap<Long,Demand> demands = new TreeMap<>();
    private final TreeMap<Long,TreeMap<Long,Double>> receipts = new TreeMap<>();
    private final Field pending;
    private Field current, next;
    private long tick;
    private double multiplier = 1, pendingTotal, total;
    private final double seconds;
    private double survival;
    private Weather weather = Weather.CALM;
    private final double[] flow = new double[4];
    private static final int[] DX = {-1,1,0,0}, DZ = {0,0,-1,1};
    private double environment, decay, rain, consumed, discarded, remaining, peak;

    public Pollution(String dimension) {
        this(dimension, Settings.defaults(), Hotspots.Mode.GRID4);
    }
    public Pollution(String dimension, Settings settings, Hotspots.Mode mode) {
        if (dimension.isBlank()) throw new IllegalArgumentException("dimension");
        this.dimension = dimension;
        this.settings = settings;
        hotspots = new Hotspots(mode, settings.accumulationTicks);
        seconds = settings.spreadTicks / 20.;
        survival = StrictMath.pow(.5, seconds / settings.halfLifeSeconds);
        fallback = new Profile(settings.defaultAbsorption, 1, 0, true);
        pending = new Field(settings.pageSize);
        current = new Field(settings.pageSize);
        next = new Field(settings.pageSize);
        weather(Weather.CALM);
    }

    /** Optional transient instrumentation. Observers must not mutate this field. */
    public interface Absorption { void record(int x,int z,Profile profile,double removed,double fresh); }
    public interface Cell { void visit(int x,int z,double value); }
    private Absorption observer;
    public void observe(Absorption value) { observer=value; }
    public void visitCells(Cell action) { current.forEach(action::visit); }
    public void depletion(Depletion value) { damage=value; }
    public int damagedCells() {return damage==null?0:damage.size();}
    public double efficiency(int x,int z) {
        return damage==null?1:Depletion.efficiency(damage.damage(x,z,publishedAt()));
    }
    /** Apply server settings after restore without discarding air, profiles or the model clock. */
    public void transport(double halfLife,double diffusion,double threshold) {
        var s=settings;
        if(s.halfLifeSeconds==halfLife && s.diffusion==diffusion && s.threshold==threshold) return;
        var changed=new Settings(s.accumulationTicks,s.spreadTicks,s.pageSize,threshold,diffusion,halfLife,
                s.defaultAbsorption,s.cutoff,s.spreadUnloaded);
        if(seconds*(4*diffusion+Math.abs(weather.east)+Math.abs(weather.south))>1) throw new IllegalArgumentException("wind + diffusion");
        settings=changed;survival=StrictMath.pow(.5,seconds/halfLife);weather(weather);
    }
    public String dimension() { return dimension; }
    public long elapsed() { return tick; }
    public long publishedAt() { return tick - tick % settings.spreadTicks; }
    public double concentration(int cx, int cz) { return current.get(cx, cz); }
    public Hotspots hotspots() { return hotspots; }
    public double total() { return total; }
    /** Largest residual in a chunk at the last publication. No coordinates or extra field scan. */
    public double peak() { return peak; }
    public double pending() { return pendingTotal; }
    public Storage storage() {
        return new Storage(current.size(), current.pages(), current.pages()+next.pages()+pending.pages(),
                current.arrayBytes()+next.arrayBytes()+pending.arrayBytes());
    }
    public Profile profile(int cx, int cz) { return profiles.getOrDefault(Field.key(cx,cz), fallback); }
    public void sample(int cx, int cz, double absorptionPerMinute, double rainExposure) {
        profiles.put(Field.key(cx,cz), new Profile(absorptionPerMinute, rainExposure, tick, false));
    }
    public void loaded(int cx, int cz, boolean value) {
        if (settings.spreadUnloaded) return;
        if (value) loaded.add(Field.key(cx,cz)); else loaded.remove(Field.key(cx,cz));
    }
    private boolean active(int x, int z) { return settings.spreadUnloaded || loaded.contains(Field.key(x,z)); }
    public void multiplier(double value) { multiplier = nonnegative(value); }
    /** A weather snapshot applies to the next transfer and remains valid until replaced. */
    public void weather(Weather value) {
        double limit = seconds * (4 * settings.diffusion + Math.abs(value.east) + Math.abs(value.south));
        if (limit > 1) throw new IllegalArgumentException("outgoing fraction exceeds 1: " + limit);
        for (int i = 0; i < 4; i++)
            flow[i] = seconds * (settings.diffusion + Math.max(0, value.east * DX[i] + value.south * DZ[i]));
        weather = value;
    }

    /** Coordinates here are blocks, not chunks. Raw dose is the sum of confirmed channels, before scaling. */
    public double emit(int x, int y, int z, double rawDose) {
        double dose = nonnegative(nonnegative(rawDose) * multiplier);
        if (dose == 0) return 0;
        double sum = nonnegative(pendingTotal + dose);
        nonnegative(total + sum);
        pending.add(x >> 4, z >> 4, dose);
        hotspots.record(tick + 1, x, y, z, dose);
        pendingTotal = sum;
        return dose;
    }
    /** Direct atmospheric correction, in absolute units, not an industrial source. */
    public void addAir(int cx,int cz,double amount) {
        double sum=nonnegative(total+nonnegative(amount));
        nonnegative(sum+pendingTotal);
        if(amount==0)return;
        current.add(cx,cz,amount);
        total=sum;
        peak=Math.max(peak,current.get(cx,cz));
    }

    /** Closed disk in chunk coordinates. Visit occupied cells only, never load terrain. */
    public double clearAir(int cx,int cz,int radius) {
        if(radius<0)throw new IllegalArgumentException("negative radius");
        class Disk implements Field.Transform {
            double removed,kept,top;
            public double apply(int x,int z,double value) {
                long dx=(long)x-cx,dz=(long)z-cz;
                if(Math.abs(dx)<=radius && Math.abs(dz)<=radius && dx*dx+dz*dz<=(long)radius*radius) {
                    removed+=value;
                    return 0;
                }
                kept+=value;top=Math.max(top,value);
                return value;
            }
        }
        var disk=new Disk();
        current.finish(disk); total=disk.kept; peak=disk.top;
        disk.kept=0;
        pending.finish(disk); pendingTotal=disk.kept;
        return disk.removed;
    }
    public double clearAllAir() {
        double removed=total+pendingTotal;
        current.clear();pending.clear();total=pendingTotal=peak=0;
        return removed;
    }

    /** Sink identity is local to the chunk. A receipt is a read-only result of the last completed step. */
    public void register(int cx, int cz, long id, double perMinute) {
        if (id < 0 || nonnegative(perMinute) == 0) throw new IllegalArgumentException("invalid sink");
        demands.computeIfAbsent(Field.key(cx,cz), k -> new Demand()).put(new Sink(id,perMinute));
    }
    public void unregister(int cx, int cz, long id) {
        long key = Field.key(cx,cz);
        Demand d = demands.get(key);
        if (d == null || d.rates.remove(id) == null) return;
        if (d.rates.isEmpty()) demands.remove(key);
        else d.sum = d.rates.values().stream().mapToDouble(Double::doubleValue).sum();
    }
    public double receipt(int cx, int cz, long id) {
        var r = receipts.get(Field.key(cx,cz));
        return r == null ? 0 : r.getOrDefault(id, 0.);
    }

    /** Ephemeral requests, never part of a world snapshot. Keys are local to a chunk. */
    public static final class Requests {
        private final TreeMap<Long,TreeMap<String,Double>> rates=new TreeMap<>();
        private final Map<Long,Double> fractions=new HashMap<>();
        private boolean sealed;
        public boolean add(int x,int z,String id,double rate) {
            if(sealed)throw new IllegalStateException("request window closed");
            if(id.isBlank() || !Double.isFinite(rate) || rate<=0 || rate>1e12)
                throw new IllegalArgumentException("invalid request");
            return rates.computeIfAbsent(Field.key(x,z),k->new TreeMap<>()).putIfAbsent(id,rate)==null;
        }
        public OptionalDouble receipt(int x,int z,String id) {
            var row=rates.get(Field.key(x,z));
            Double value=sealed && row!=null?row.get(id):null;
            return value==null?OptionalDouble.empty():OptionalDouble.of(value*fractions.getOrDefault(Field.key(x,z),0.));
        }
    }
    public boolean transferDue(){return (tick+1)%settings.spreadTicks==0;}
    /** Null between transport boundaries. Closing the statistics window never moves mass. */
    public Balance tick() {return tick(null);}
    public Balance tick(Requests requests) {
        if(requests!=null && (requests.sealed || !transferDue()))throw new IllegalStateException("wrong step");
        tick++;
        if (tick % settings.accumulationTicks == 0) hotspots.close(tick);
        if (tick % settings.spreadTicks != 0) return null;
        environment = decay = rain = consumed = discarded = remaining = peak = 0;
        receipts.clear();
        pending.forEach(current::add);
        next.resetForReuse();
        current.forEach(this::distribute);
        pending.clear();
        next.finish((x,z,mass)->collect(x,z,mass,requests));
        if(requests!=null)requests.sealed=true;
        Field swap = current; current = next; next = swap;
        var balance = new Balance(tick, total, pendingTotal, environment, decay, rain, consumed, discarded, remaining);
        total = remaining;
        pendingTotal = 0;
        return balance;
    }

    private void distribute(int x, int z, double mass) {
        if (!active(x,z)) { next.add(x,z,mass); return; }
        Profile p = profiles.isEmpty() ? fallback : profile(x,z);
        double capacity=p.absorptionPerMinute*(seconds/60);
        double absorbed=damage==null || p.estimated ? Math.min(mass,capacity)
                : damage.take(x,z,mass,capacity,tick,settings.spreadTicks);
        environment += absorbed;
        if (observer != null) observer.record(x,z,p,absorbed,pending.get(x,z));
        double dry = (mass - absorbed) * survival;
        decay += (mass - absorbed) - dry;
        double available = weather.rain == 0 ? dry : dry * StrictMath.exp(-weather.rain * p.rainExposure * seconds);
        rain += dry - available;
        double left = available;
        if (available >= settings.threshold && available > 0) {
            for (int i = 0; i < 4; i++) {
                int nx = x + DX[i], nz = z + DZ[i];
                if (flow[i] == 0 || !active(nx,nz)) continue;
                double moved = Math.min(left, available * flow[i]);
                next.add(nx,nz,moved);
                left -= moved;
            }
        }
        next.add(x,z,left);
    }

    private double collect(int x, int z, double mass,Requests requests) {
        if (active(x,z)) {
            long key = Field.key(x,z);
            Demand d = demands.isEmpty() ? null : demands.get(key);
            var row=requests==null?null:requests.rates.get(key);
            if (d != null || row!=null) {
                double sum=d==null?0:d.sum;
                if(row!=null)for(double rate:row.values())sum+=rate;
                double amount = Math.min(mass, sum * (seconds / 60));
                if(d!=null) {
                    var r = new TreeMap<Long,Double>();
                    for (var entry : d.rates.entrySet()) r.put(entry.getKey(), amount * (entry.getValue() / sum));
                    receipts.put(key, r);
                }
                if(row!=null)requests.fractions.put(key,amount/sum);
                consumed += amount;
                mass -= amount;
            }
            if (mass < settings.cutoff) { discarded += mass; return 0; }
        }
        peak = Math.max(peak, mass);
        remaining += mass;
        return mass;
    }

    private static final int FORMAT = 0x54535001; // TSP, version 1
    /** Offline checkpoint. Not a transaction with Minecraft. CRC guards accidental corruption. */
    public byte[] snapshot() throws IOException {
        var buffer = new ByteArrayOutputStream();
        var out = new DataOutputStream(buffer);
        out.writeInt(FORMAT); out.writeUTF(dimension); out.writeUTF(hotspots.mode().name());
        out.writeInt(settings.accumulationTicks); out.writeInt(settings.spreadTicks); out.writeInt(settings.pageSize);
        out.writeDouble(settings.threshold); out.writeDouble(settings.diffusion); out.writeDouble(settings.halfLifeSeconds);
        out.writeDouble(settings.defaultAbsorption); out.writeDouble(settings.cutoff); out.writeBoolean(settings.spreadUnloaded);
        out.writeLong(tick); out.writeDouble(multiplier); out.writeDouble(total); out.writeDouble(pendingTotal);
        out.writeDouble(weather.east); out.writeDouble(weather.south); out.writeDouble(weather.rain);
        current.write(out); pending.write(out); hotspots.write(out);
        out.writeInt(profiles.size());
        for (var e : profiles.entrySet()) {
            out.writeLong(e.getKey()); Profile p = e.getValue();
            out.writeDouble(p.absorptionPerMinute); out.writeDouble(p.rainExposure); out.writeLong(p.sampledAt);
        }
        out.writeInt(loaded.size());
        for (long key : loaded) out.writeLong(key);
        out.writeInt(demands.size());
        for (var e : demands.entrySet()) {
            out.writeLong(e.getKey()); out.writeDouble(e.getValue().sum); writeRates(out, e.getValue().rates);
        }
        out.writeInt(receipts.size());
        for (var e : receipts.entrySet()) { out.writeLong(e.getKey()); writeRates(out, e.getValue()); }
        var crc = new CRC32C();
        crc.update(buffer.toByteArray()); out.writeInt((int) crc.getValue());
        return buffer.toByteArray();
    }
    private static void writeRates(DataOutput out, TreeMap<Long,Double> values) throws IOException {
        out.writeInt(values.size());
        for (var e : values.entrySet()) { out.writeLong(e.getKey()); out.writeDouble(e.getValue()); }
    }
    private static int count(DataInput in) throws IOException {
        int n = in.readInt();
        if (n < 0) throw new IOException("invalid record count");
        return n;
    }
    public static Pollution restore(byte[] data) throws IOException {
        if (data.length < 8) throw new IOException("truncated snapshot");
        var crc = new CRC32C();
        crc.update(data, 0, data.length - 4);
        if ((int) crc.getValue() != java.nio.ByteBuffer.wrap(data).getInt(data.length - 4)) throw new IOException("CRC32C");
        try (var in = new DataInputStream(new ByteArrayInputStream(data, 0, data.length - 4))) {
            if (in.readInt() != FORMAT) throw new IOException("snapshot version");
            String name = in.readUTF();
            var mode = Hotspots.Mode.valueOf(in.readUTF());
            var settings = new Settings(in.readInt(),in.readInt(),in.readInt(),in.readDouble(),in.readDouble(),
                    in.readDouble(),in.readDouble(),in.readDouble(),in.readBoolean());
            var p = new Pollution(name,settings,mode);
            p.tick = in.readLong(); p.multiplier(in.readDouble());
            p.total = nonnegative(in.readDouble()); p.pendingTotal = nonnegative(in.readDouble());
            p.weather(new Weather(in.readDouble(), in.readDouble(), in.readDouble()));
            p.current.read(in); p.pending.read(in); p.hotspots.read(in, p.tick);
            p.current.forEach((x,z,mass) -> p.peak = Math.max(p.peak,mass));
            for (int i = count(in); i > 0; i--)
                p.profiles.put(in.readLong(), new Profile(in.readDouble(),in.readDouble(),in.readLong(),false));
            for (int i = count(in); i > 0; i--) p.loaded.add(in.readLong());
            for (int i = count(in); i > 0; i--) {
                long key = in.readLong();
                Demand d = new Demand(); d.sum = nonnegative(in.readDouble());
                for (int j = count(in); j > 0; j--) d.rates.put(in.readLong(),nonnegative(in.readDouble()));
                p.demands.put(key,d);
            }
            for (int i = count(in); i > 0; i--) {
                long key = in.readLong();
                var rates = new TreeMap<Long,Double>();
                for (int j = count(in); j > 0; j--) rates.put(in.readLong(),nonnegative(in.readDouble()));
                p.receipts.put(key,rates);
            }
            if (in.available() != 0) throw new IOException("trailing bytes");
            return p;
        } catch (IllegalArgumentException ex) { throw new IOException("invalid snapshot", ex); }
    }
}
