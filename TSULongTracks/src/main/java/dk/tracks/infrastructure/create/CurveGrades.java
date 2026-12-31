package dk.tracks.infrastructure.create;

import com.simibubi.create.content.trains.track.BezierConnection;
import dk.tracks.application.GradePlanner;
import dk.tracks.application.IGradedCurve;
import dk.tracks.domain.GradeGeometry;
import dk.tracks.domain.GradeSettings;
import dk.tracks.domain.SmartGrade;
import java.util.Optional;
import net.minecraft.world.phys.Vec3;

public final class CurveGrades {
    private CurveGrades() {}

    /** Injected into Create runtime data. Call only during curve resolution. */
    public interface Metrics {
        /** Updates derived metrics for a successfully fitted profile. */
        void longTracks$apply(SmartGrade grade);
    }

    /** Writable side of a Create connection, used only while constructing or restoring it. */
    public interface Owner extends IGradedCurve {
        /** Replaces any previous profile. An unsupported version or shape restores stock behavior. */
        void longTracks$enable(int version, GradeSettings settings);
    }

    /** Compatibility accessor for Create integrations. Returns null for a stock curve. */
    public static SmartGrade of(BezierConnection curve) {
        return ((IGradedCurve) curve).longTracks$grade().orElse(null);
    }

    public static Optional<SmartGrade> plan(BezierConnection curve, int version,
            GradeSettings settings) {
        if (curve.smoothing != null) {
            return Optional.empty();
        }
        Vec3 a = curve.starts.getFirst();
        Vec3 b = curve.starts.getSecond();
        Vec3 from = curve.axes.getFirst();
        Vec3 to = curve.axes.getSecond();
        if (GradeGeometry.isTurn(a, b, from, to, version, settings,
                curve.bePositions.getFirst(), curve.bePositions.getSecond())) {
            // Create can use different handles for the two directions of an asymmetric turn.
            BezierConnection high = a.y > b.y ? curve : curve.secondary();
            return GradePlanner.resolve(GradeGeometry.turn(high.starts.getFirst(), high.starts.getSecond(),
                    high.axes.getFirst(), high.axes.getSecond(), high.getHandleLength(), settings));
        }
        return GradePlanner.plan(a, b, from, to, version, settings);
    }
}
