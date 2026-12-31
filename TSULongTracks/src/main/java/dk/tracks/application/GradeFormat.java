package dk.tracks.application;

import dk.tracks.domain.GradeSettings;

/** Stable bit layout shared by player data, saved Create curves and the network protocol. */
public final class GradeFormat {
    private GradeFormat() {}

    public static int pack(GradeSettings value) {
        return value.radius() | (value.minBend() << 8) | ((value.factor() - 150) << 16) | (value.preferred() << 24);
    }

    public static GradeSettings unpack(int bits) {
        return unpack(bits, 0);
    }

    public static GradeSettings unpack(int bits, int limit) {
        return new GradeSettings(bits & 255, (bits >>> 8) & 255, 150 + ((bits >>> 16) & 255), bits >>> 24, limit);
    }
}
