package dk.tracks.infrastructure.create;

import com.simibubi.create.content.trains.track.BezierConnection;
import dk.tracks.application.GradePlanner;
import dk.tracks.application.IGradedCurve;
import dk.tracks.domain.GradeGeometry;
import dk.tracks.domain.GradeSettings;
import dk.tracks.domain.SmartGrade;

public final class CurveGrades {
    private CurveGrades() {}

    public interface Metrics {
        void longTracks$apply(SmartGrade grade);
    }

    public interface Owner extends IGradedCurve {
        void longTracks$enable(int version, GradeSettings settings);
    }

    public static SmartGrade of(BezierConnection curve) {
        return ((IGradedCurve) curve).longTracks$grade();
    }

    public static SmartGrade plan(BezierConnection curve, int version, GradeSettings settings) {
        if (curve.smoothing != null) {
            return null;
        }
        var a = curve.starts.getFirst();
        var b = curve.starts.getSecond();
        var from = curve.axes.getFirst();
        var to = curve.axes.getSecond();
        if (GradeGeometry.isTurn(a, b, from, to, version, settings,
                curve.bePositions.getFirst(), curve.bePositions.getSecond())) {
            // Create can use different handles for the two directions of an asymmetric turn.
            var high = a.y > b.y ? curve : curve.secondary();
            return GradePlanner.resolve(GradeGeometry.turn(high.starts.getFirst(), high.starts.getSecond(),
                    high.axes.getFirst(), high.axes.getSecond(), high.getHandleLength(), settings));
        }
        return GradePlanner.plan(a, b, from, to, version, settings);
    }
}
