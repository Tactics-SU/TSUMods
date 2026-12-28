package su.tactics.tsubiters.waves;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Translation of the actual body, not an eye ray or a filled diagonal box. Work lanes are horizontal. */
record RaidPassage(AABB body, Vec3 delta) {
    static final double EPS = 1.e-5;
    static final double REACH = .85;

    RaidPassage {
        body = body.deflate(EPS);
    }

    AABB bounds() { return body.expandTowards(delta); }

    /** First entry fraction along the segment, or infinity if the interiors never overlap. */
    double entry(AABB shape) {
        double x0 = body.minX - shape.maxX, x1 = body.maxX - shape.minX;
        double y0 = body.minY - shape.maxY, y1 = body.maxY - shape.minY;
        double z0 = body.minZ - shape.maxZ, z1 = body.maxZ - shape.minZ;
        if (separated(x0, x1, delta.x) || separated(y0, y1, delta.y) || separated(z0, z1, delta.z))
            return Double.POSITIVE_INFINITY;
        double enter = Math.max(0, Math.max(low(x0, x1, delta.x), Math.max(low(y0, y1, delta.y), low(z0, z1, delta.z))));
        double leave = Math.min(1, Math.min(high(x0, x1, delta.x), Math.min(high(y0, y1, delta.y), high(z0, z1, delta.z))));
        return enter < leave ? enter : Double.POSITIVE_INFINITY;
    }

    private static boolean separated(double min, double max, double v) { return v == 0 && (min >= 0 || max <= 0); }

    private static double low(double min, double max, double v) {
        return v == 0 ? Double.NEGATIVE_INFINITY : v > 0 ? -max / v : -min / v;
    }

    private static double high(double min, double max, double v) {
        return v == 0 ? Double.POSITIVE_INFINITY : v > 0 ? -min / v : -max / v;
    }

    /** Exact gap to the colliding shape, including partial/extended shapes. An embedded body is not contact. */
    static boolean reaches(AABB body, AABB shape) {
        if (body.intersects(shape)) return false;
        double x = gap(body.minX, body.maxX, shape.minX, shape.maxX);
        double y = gap(body.minY, body.maxY, shape.minY, shape.maxY);
        double z = gap(body.minZ, body.maxZ, shape.minZ, shape.maxZ);
        return x * x + y * y + z * z <= REACH * REACH;
    }

    private static double gap(double a, double b, double c, double d) { return Math.max(0, Math.max(c - b, a - d)); }
}
