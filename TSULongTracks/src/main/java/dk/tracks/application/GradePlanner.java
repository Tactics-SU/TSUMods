package dk.tracks.application;

import dk.tracks.domain.GradeFitter;
import dk.tracks.domain.GradeGeometry;
import dk.tracks.domain.GradeSettings;
import dk.tracks.domain.SmartGrade;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.world.phys.Vec3;

/** Cache immutable solutions only. No level, player or Create connection is retained. */
public final class GradePlanner {
    private GradePlanner() {}

    private static final Map<GradeGeometry, Optional<SmartGrade>> CACHE =
            java.util.Collections.synchronizedMap(new LinkedHashMap<>(256, .75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<GradeGeometry, Optional<SmartGrade>> entry) {
                    return size() > 256;
                }
            });

    /** Empty when Create should keep its original curve. Cache both successful and rejected fits. */
    public static Optional<SmartGrade> resolve(Optional<GradeGeometry> geometry) {
        return geometry.flatMap(key -> CACHE.computeIfAbsent(key, GradeFitter::fit));
    }

    public static Optional<SmartGrade> plan(Vec3 a, Vec3 b, Vec3 from, Vec3 to) {
        return plan(a, b, from, to, 4, GradeSettings.DEFAULT);
    }

    public static Optional<SmartGrade> plan(Vec3 a, Vec3 b, Vec3 from, Vec3 to,
            int version, GradeSettings settings) {
        return resolve(GradeGeometry.straight(a, b, from, to, version, settings));
    }
}
