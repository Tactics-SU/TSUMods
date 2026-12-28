package su.tactics.tsupollution;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.TreeMap;

/** Independent of transport. Coordinates denote block centres. A microcluster never crosses an XZ chunk. */
public final class Hotspots {
    public enum Mode { GRID4, CENTROID8, MICRO }
    public record Spot(double x, double y, double z, double recent, double history, long lastTick) {}
    public record Summary(int chunkX, int chunkZ, double recent, double history, long lastTick) {}
    public record Result<T>(long tick, List<T> entries, boolean truncated) {
        public Result { entries = List.copyOf(entries); }
    }

    private static final double LOG2 = StrictMath.log(2);
    private static final double MIN_RATE = 1e-9;
    private static final double RADIUS_SQUARED = 16;
    private static final int SHORT = 1200, LONG = 12000;
    private static double decay(long ticks, int halfLife) { return StrictMath.exp(-LOG2 * ticks / halfLife); }

    private static class Rate {
        long last, pendingTick;
        double recent, history, pending;
        void add(long tick, double dose) {
            pending += dose;
            pendingTick = tick;
        }
        void close(Hotspots h, long end) {
            long delta = end - h.closedAt(last);
            recent = recent * decay(delta, SHORT) + pending * h.fastGain;
            history = history * decay(delta, LONG) + pending * h.slowGain;
            last = pendingTick;
            pending = 0;
        }
        void write(DataOutput out) throws IOException {
            out.writeLong(last); out.writeLong(pendingTick);
            out.writeDouble(recent); out.writeDouble(history); out.writeDouble(pending);
        }
        void read(DataInput in) throws IOException {
            last = in.readLong(); pendingTick = in.readLong();
            recent = Emission.nonnegative(in.readDouble()); history = Emission.nonnegative(in.readDouble());
            pending = Emission.nonnegative(in.readDouble());
        }
    }
    private static class Cell extends Rate {
        final long id;
        double x, y, z;
        Cell(long id, double x, double y, double z) { this.id = id; this.x = x; this.y = y; this.z = z; }
    }
    private static final class Centre extends Cell {
        double px, py, pz;
        Centre(long id, double x, double y, double z) { super(id, x, y, z); }
        void push(double bx, double by, double bz, double dose) {
            double fraction = dose / (pending + dose);
            px += (bx - px) * fraction;
            py += (by - py) * fraction;
            pz += (bz - pz) * fraction;
        }
        @Override void close(Hotspots h, long end) {
            double weight = pending * h.slowGain;
            super.close(h, end);
            if (history > 0) {
                double f = weight / history;
                x += (px - x) * f; y += (py - y) * f; z += (pz - z) * f;
            }
        }
    }
    private static final class Chunk extends Rate {
        final ArrayList<Cell> cells = new ArrayList<>();
        final HashMap<Long, Cell> byId = new HashMap<>();
        void insert(Cell cell, Mode mode) {
            cells.add(cell);
            if (mode != Mode.MICRO) byId.put(cell.id, cell);
        }
    }

    private final Mode mode;
    private final int interval;
    private final double fastGain, slowGain;
    private final TreeMap<Long, Chunk> chunks = new TreeMap<>();
    private final List<Rate> dirty = new ArrayList<>();
    private long closed, previousKey;
    private Chunk previous;

    Hotspots(Mode mode, int interval) {
        this.mode = java.util.Objects.requireNonNull(mode);
        this.interval = interval;
        fastGain = (1 - decay(interval, SHORT)) * 1200 / interval;
        slowGain = (1 - decay(interval, LONG)) * 1200 / interval;
    }
    public Mode mode() { return mode; }
    private long closedAt(long tick) { return ((tick + interval - 1) / interval) * interval; }
    private long age(Rate r) { return closed - closedAt(r.last); }
    private double shortRate(Rate r) { return r.recent * decay(age(r), SHORT); }
    private double longRate(Rate r) { return r.history * decay(age(r), LONG); }
    private boolean expired(Rate r) { return shortRate(r) < MIN_RATE && longRate(r) < MIN_RATE; }

    void record(long tick, int x, int y, int z, double dose) {
        long key = Field.key(x >> 4, z >> 4);
        if (previous == null || previousKey != key) {
            previousKey = key;
            previous = chunks.computeIfAbsent(key, k -> new Chunk());
        }
        Chunk chunk = previous;
        Cell cell = mode == Mode.MICRO ? nearest(chunk, x + .5, y + .5, z + .5) : voxel(chunk, x, y, z);
        if (cell.pending == 0) dirty.add(cell);
        if (chunk.pending == 0) dirty.add(chunk);
        if (cell instanceof Centre c) c.push(x + .5, y + .5, z + .5, dose);
        cell.add(tick, dose);
        chunk.add(tick, dose);
    }
    private Cell voxel(Chunk chunk, int x, int y, int z) {
        int shift = mode == Mode.GRID4 ? 2 : 3;
        int localX = (x & 15) >> shift, localZ = (z & 15) >> shift;
        long id = ((long) (y >> shift) << 4) | (localX << 2) | localZ;
        Cell cell = chunk.byId.get(id);
        if (cell == null) {
            cell = shift == 2 ? new Cell(id, (x & ~3) + 2., (y & ~3) + 2., (z & ~3) + 2.)
                              : new Centre(id, x + .5, y + .5, z + .5);
            chunk.insert(cell, mode);
        }
        return cell;
    }
    private Cell nearest(Chunk chunk, double x, double y, double z) {
        Cell best = null;
        double limit = RADIUS_SQUARED;
        // Centres remain fixed until the window closes. Ties use insertion order.
        for (Cell c : chunk.cells) {
            double dx = c.x - x, dy = c.y - y, dz = c.z - z;
            double d = dx*dx + dy*dy + dz*dz;
            if (d <= limit && (best == null || d < limit)) { best = c; limit = d; }
        }
        if (best == null) {
            best = new Centre(0, x, y, z);
            chunk.insert(best, mode);
        }
        return best;
    }
    void close(long tick) {
        for (Rate r : dirty) r.close(this, tick);
        dirty.clear();
        long before = closed;
        closed = tick;
        if (before / 1200 != tick / 1200) {
            previous = null;
            chunks.values().removeIf(chunk -> {
                chunk.cells.removeIf(cell -> {
                    if (!expired(cell)) return false;
                    chunk.byId.remove(cell.id);
                    return true;
                });
                return chunk.cells.isEmpty();
            });
        }
    }
    public int count() { return chunks.values().stream().mapToInt(c -> c.cells.size()).sum(); }

    /** Inclusive rectangle in chunk coordinates. Stable key order, not a top-K query. */
    public Result<Summary> area(int x0, int z0, int x1, int z1, int limit) {
        if (x1 < x0 || z1 < z0 || limit < 1) throw new IllegalArgumentException("invalid area");
        var out = new ArrayList<Summary>();
        for (var entry : chunks.subMap(Field.key(x0, 0), true, Field.key(x1, -1), true).entrySet()) {
            int z = Field.z(entry.getKey());
            Chunk c = entry.getValue();
            if (z < z0 || z > z1 || c.last == 0 || expired(c)) continue;
            if (out.size() == limit) return new Result<>(closed, out, true);
            out.add(new Summary(Field.x(entry.getKey()), z, shortRate(c), longRate(c), c.last));
        }
        return new Result<>(closed, out, false);
    }
    public Result<Spot> detail(int cx, int cz, int limit) {
        if (limit < 1) throw new IllegalArgumentException("invalid limit");
        var out = new ArrayList<Spot>();
        Chunk chunk = chunks.get(Field.key(cx, cz));
        if (chunk != null) for (Cell c : chunk.cells) {
            if (c.last == 0 || expired(c)) continue;
            if (out.size() == limit) return new Result<>(closed, out, true);
            out.add(new Spot(c.x, c.y, c.z, shortRate(c), longRate(c), c.last));
        }
        return new Result<>(closed, out, false);
    }

    void write(DataOutput out) throws IOException {
        out.writeInt(chunks.size());
        for (var e : chunks.entrySet()) {
            out.writeLong(e.getKey());
            Chunk chunk = e.getValue();
            chunk.write(out);
            out.writeInt(chunk.cells.size());
            for (Cell cell : chunk.cells) {
                out.writeLong(cell.id); cell.write(out);
                out.writeDouble(cell.x); out.writeDouble(cell.y); out.writeDouble(cell.z);
                if (cell instanceof Centre c) { out.writeDouble(c.px); out.writeDouble(c.py); out.writeDouble(c.pz); }
            }
        }
    }
    void read(DataInput in, long tick) throws IOException {
        closed = tick / interval * interval;
        int n = in.readInt();
        if (n < 0) throw new IOException("invalid chunk count");
        for (int i = 0; i < n; i++) {
            Chunk chunk = new Chunk();
            if (chunks.put(in.readLong(), chunk) != null) throw new IOException("duplicate hot chunk");
            chunk.read(in);
            if (chunk.pending > 0) dirty.add(chunk);
            int size = in.readInt();
            if (size <= 0) throw new IOException("empty hot chunk");
            for (int j = 0; j < size; j++) {
                long id = in.readLong();
                Cell cell = mode == Mode.GRID4 ? new Cell(id,0,0,0) : new Centre(id,0,0,0);
                cell.read(in);
                cell.x = in.readDouble(); cell.y = in.readDouble(); cell.z = in.readDouble();
                if (cell instanceof Centre c) { c.px = in.readDouble(); c.py = in.readDouble(); c.pz = in.readDouble(); }
                chunk.insert(cell, mode);
                if (cell.pending > 0) dirty.add(cell);
            }
        }
    }
}
