package su.tactics.tsupollution;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Arrays;
import java.util.TreeMap;

/** Sparse XZ plane. Each page has a dense payload but iteration skips empty cells. */
final class Field {
    interface Visitor { void visit(int x, int z, double value); }
    private static final class Page {
        final double[] values;
        final long[] occupied;
        Page(int size) {
            values = new double[size * size];
            occupied = new long[values.length / 64];
        }
        void clear() {
            Arrays.fill(values, 0);
            Arrays.fill(occupied, 0);
        }
    }

    private final int shift, mask;
    private final TreeMap<Long, Page> pages = new TreeMap<>();
    private long cachedKey;
    private Page cachedPage;
    private int count;

    Field(int size) {
        if (size != 8 && size != 16 && size != 32) throw new IllegalArgumentException("page size");
        shift = Integer.numberOfTrailingZeros(size);
        mask = size - 1;
    }

    static long key(int x, int z) { return ((long) x << 32) | (z & 0xffffffffL); }
    static int x(long key) { return (int) (key >> 32); }
    static int z(long key) { return (int) key; }
    private int index(int x, int z) { return ((z & mask) << shift) | (x & mask); }

    double get(int x, int z) {
        Page page = pages.get(key(x >> shift, z >> shift));
        return page == null ? 0 : page.values[index(x, z)];
    }

    void add(int x, int z, double amount) {
        if (amount == 0) return;
        long k = key(x >> shift, z >> shift);
        if (cachedPage == null || k != cachedKey) {
            cachedKey = k;
            cachedPage = pages.get(k);
            if (cachedPage == null) {
                cachedPage = new Page(mask + 1);
                pages.put(k, cachedPage);
            }
        }
        int i = index(x, z);
        double previous = cachedPage.values[i];
        cachedPage.values[i] = Emission.nonnegative(previous + amount);
        if (previous == 0) {
            cachedPage.occupied[i >>> 6] |= 1L << (i & 63);
            count++;
        }
    }

    void forEach(Visitor action) {
        for (var entry : pages.entrySet()) {
            int x0 = x(entry.getKey()) << shift, z0 = z(entry.getKey()) << shift;
            Page page = entry.getValue();
            for (int w = 0; w < page.occupied.length; w++) {
                for (long bits = page.occupied[w]; bits != 0; bits &= bits - 1) {
                    int slot = (w << 6) + Long.numberOfTrailingZeros(bits);
                    action.visit(x0 + (slot & mask), z0 + (slot >>> shift), page.values[slot]);
                }
            }
        }
    }

    /** Transform the completed buffer only; incoming flux is never sent on in the same step. */
    interface Transform { double apply(int x, int z, double amount); }
    void finish(Transform transform) {
        cachedPage = null;
        var it = pages.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            int x0 = x(entry.getKey()) << shift, z0 = z(entry.getKey()) << shift;
            Page page = entry.getValue();
            boolean empty = true;
            for (int w = 0; w < page.occupied.length; w++) {
                for (long bits = page.occupied[w]; bits != 0; bits &= bits - 1) {
                    int slot = (w << 6) + Long.numberOfTrailingZeros(bits);
                    double v = transform.apply(x0 + (slot & mask), z0 + (slot >>> shift), page.values[slot]);
                    page.values[slot] = v;
                    if (v == 0) {
                        page.occupied[w] &= ~(1L << (slot & 63));
                        count--;
                    } else empty = false;
                }
            }
            if (empty) it.remove();
        }
    }

    void resetForReuse() {
        cachedPage = null;
        for (Page page : pages.values()) page.clear();
        count = 0;
    }

    void clear() { cachedPage = null; pages.clear(); count = 0; }
    int size() { return count; }
    int pages() { return pages.size(); }
    long arrayBytes() { return (long) pages.size() * (mask + 1) * (mask + 1) * 65 / 8; }

    void write(DataOutput out) throws IOException {
        out.writeInt(count);
        try {
            forEach((x, z, value) -> {
                try { out.writeLong(key(x, z)); out.writeDouble(value); }
                catch (IOException e) { throw new java.io.UncheckedIOException(e); }
            });
        } catch (java.io.UncheckedIOException e) { throw e.getCause(); }
    }

    void read(DataInput in) throws IOException {
        int n = in.readInt();
        if (n < 0) throw new IOException("negative cell count");
        for (int i = 0; i < n; i++) {
            long k = in.readLong();
            double v = Emission.nonnegative(in.readDouble());
            if (v == 0 || get(x(k), z(k)) != 0) throw new IOException("invalid cell");
            add(x(k), z(k), v);
        }
    }
}
