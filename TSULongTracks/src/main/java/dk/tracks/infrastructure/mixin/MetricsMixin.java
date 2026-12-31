package dk.tracks.infrastructure.mixin;

import dk.tracks.domain.SmartGrade;
import dk.tracks.infrastructure.create.CurveGrades;
import java.util.Arrays;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(targets = "com.simibubi.create.content.trains.track.BezierConnection$Runtime", remap = false)
abstract class MetricsMixin implements CurveGrades.Metrics {
    @Shadow @Final @Mutable private double length;
    @Shadow @Final @Mutable private int segments;
    @Shadow @Final @Mutable private float[] stepLUT;
    @Unique private volatile boolean longTracks$applied;

    public void longTracks$apply(SmartGrade grade) {
        if (longTracks$applied) {
            return;
        }
        length = grade.length;
        segments = (int) (length * 2);
        float[] steps = new float[segments + 1];
        Arrays.fill(steps, 1f);
        stepLUT = steps;
        longTracks$applied = true;
    }
}
