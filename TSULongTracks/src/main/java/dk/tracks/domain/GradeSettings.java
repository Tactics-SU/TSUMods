package dk.tracks.domain;

import java.util.Optional;
import net.minecraft.core.BlockPos;

/** Geometry of a saved curve excludes the personal placement limit. */
public record GradeSettings(int radius, int minBend, int factor, int preferred, int maxDistance) {
    public static final int MAX_CHORD_SQUARED = 2 * 256 * 256;
    public static final int MAX_DISTANCE = 362;
    public static final int FIVE_IN_32 = 65;
    public static final int MIN_RADIUS = 8;
    public static final int MAX_RADIUS = 128;
    public static final GradeSettings DEFAULT = new GradeSettings(48, FIVE_IN_32, 0);
    static final GradeSettings V2 = new GradeSettings(20, 2, 200, 0);

    public GradeSettings {
        if (!valid(radius, minBend, factor, preferred, maxDistance)) {
            throw new IllegalArgumentException("Invalid grade settings");
        }
    }

    /** Reject untrusted values before construction, including older saved bend parameters. */
    public static Optional<GradeSettings> parse(int radius, int minBend, int factor, int preferred, int maxDistance) {
        if (!valid(radius, minBend, factor, preferred, maxDistance)) {
            return Optional.empty();
        }
        return Optional.of(new GradeSettings(radius, minBend, factor, preferred, maxDistance));
    }

    public static Optional<GradeSettings> parse(int radius, int preferred, int maxDistance) {
        return parse(radius, 2, 150, preferred, maxDistance);
    }

    public GradeSettings(int radius, int preferred, int maxDistance) {
        this(radius, 2, 150, preferred, maxDistance);
    }

    public GradeSettings modern() {
        return new GradeSettings(radius, preferred, maxDistance);
    }

    public GradeSettings(int radius, int minBend, int factor, int preferred) {
        this(radius, minBend, factor, preferred, 0);
    }

    public GradeSettings geometry() {
        return maxDistance == 0 ? this : new GradeSettings(radius, minBend, factor, preferred);
    }

    public static double horizontalSquared(BlockPos a, BlockPos b) {
        double dx = (double) a.getX() - b.getX(), dz = (double) a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    public GradeSettings cappedAt(int serverLimit) {
        if (serverLimit == 0 || maxDistance > 0 && maxDistance <= serverLimit) {
            return this;
        }
        return new GradeSettings(radius, minBend, factor, preferred, serverLimit);
    }

    public boolean permits(BlockPos a, BlockPos b) {
        // Global safety envelope in XYZ, personal building standard in XZ.
        return a.distSqr(b) <= MAX_CHORD_SQUARED
                && (maxDistance == 0 || horizontalSquared(a, b) <= maxDistance * maxDistance);
    }

    public static boolean validPreference(int value) {
        return value == 0 || value >= 3 && value <= FIVE_IN_32;
    }

    private static boolean valid(int radius, int minBend, int factor, int preferred, int maxDistance) {
        return radius >= MIN_RADIUS && radius <= MAX_RADIUS && minBend >= 2 && minBend <= 16
                && factor >= 150 && factor <= 300 && validPreference(preferred)
                && maxDistance >= 0 && maxDistance <= MAX_DISTANCE;
    }
}
