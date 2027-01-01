package su.tactics.tsucolonyzone;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

public record Zone(BlockPos anchor, int n, int e, int w, int s, int u, int d, boolean preview) {
    static final int MIN_OFFSET = -64, MAX_OFFSET = 64;

    public Zone {
        if (!validOffsets(n, e, w, s, u, d)) throw new IllegalArgumentException("Invalid zone offsets");
        anchor = anchor.immutable();
    }

    static Zone defaults(BlockPos anchor) { return new Zone(anchor, 3, 3, 3, 3, 2, 0, false); }
    static boolean inRange(int value) { return value >= MIN_OFFSET && value <= MAX_OFFSET; }
    static boolean validOffsets(int n, int e, int w, int s, int u, int d) {
        return inRange(n) && inRange(e) && inRange(w) && inRange(s) && inRange(u) && inRange(d)
            && w + e >= 0 && d + u >= 0 && n + s >= 0;
    }
    int[] offsets() { return new int[]{n, e, w, s, u, d}; }
    Zone withOffsets(int n, int e, int w, int s, int u, int d) {
        if (!validOffsets(n, e, w, s, u, d) ||
            (this.n == n && this.e == e && this.w == w && this.s == s && this.u == u && this.d == d)) return this;
        return new Zone(anchor, n, e, w, s, u, d, preview);
    }
    public Zone change(int axis, int delta) {
        if (axis < 0 || axis >= 6 || (delta != -1 && delta != 1)) return this;
        int[] a = offsets();
        a[axis] += delta;
        return withOffsets(a[0], a[1], a[2], a[3], a[4], a[5]);
    }
    public Zone toggle() { return new Zone(anchor, n, e, w, s, u, d, !preview); }
    public AABB volume() {
        int x = anchor.getX(), y = anchor.getY(), z = anchor.getZ();
        return new AABB(x - w, y - d, z - n, x + e + 1, y + u + 1, z + s + 1);
    }
}
