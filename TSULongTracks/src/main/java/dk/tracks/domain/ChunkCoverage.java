package dk.tracks.domain;

import java.util.function.LongConsumer;
import java.util.function.LongPredicate;
import net.minecraft.world.phys.Vec3;

/** Chunk coordinates are packed X in the low word and Z in the high word. */
public final class ChunkCoverage {
    private ChunkCoverage() {}

    public static void trace(LongConsumer path, Vec3 start, Vec3 first, Vec3 second, Vec3 end) {
        split(path, start, first, second, end, 0);
    }

    /** Only independent external tickets can activate an arc. Never chain through our own requests. */
    public static void needed(long[] arc, LongPredicate external, LongConsumer request) {
        for (long chunk : arc) {
            if (external.test(chunk)) {
                for (long candidate : arc) {
                    if (!external.test(candidate)) {
                        request.accept(candidate);
                    }
                }
                return;
            }
        }
    }

    private static long key(Vec3 v) {
        int x = ((int) Math.floor(v.x)) >> 4;
        int z = ((int) Math.floor(v.z)) >> 4;
        return Integer.toUnsignedLong(x) | ((long) z << 32);
    }

    // A cubic lies inside its control polygon. Split only spans crossing a chunk
    // boundary, retaining both sides of near-corner crossings at the depth limit.
    private static void split(LongConsumer path, Vec3 a, Vec3 p, Vec3 q, Vec3 b, int depth) {
        long first = key(a);
        path.accept(first);
        if (first == key(b) && first == key(p) && first == key(q)) {
            return;
        }
        if (depth == 20) {
            path.accept(key(b));
            path.accept(key(p));
            path.accept(key(q));
            return;
        }
        Vec3 ap = a.lerp(p, .5);
        Vec3 pq = p.lerp(q, .5);
        Vec3 qb = q.lerp(b, .5);
        Vec3 left = ap.lerp(pq, .5);
        Vec3 right = pq.lerp(qb, .5);
        Vec3 mid = left.lerp(right, .5);
        split(path, a, ap, left, mid, depth + 1);
        split(path, mid, right, qb, b, depth + 1);
    }
}
