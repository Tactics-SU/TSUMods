package dk.tracks.mixin;

import dk.tracks.SmartGrade;
import org.spongepowered.asm.mixin.*;
import java.util.Arrays;

@Mixin(targets = "com.simibubi.create.content.trains.track.BezierConnection$Runtime", remap = false)
abstract class MetricsMixin implements SmartGrade.Metrics {
    @Shadow @Final @Mutable private double length;
    @Shadow @Final @Mutable private int segments;
    @Shadow @Final @Mutable private float[] stepLUT;
    @Unique private volatile boolean longTracks$applied;

    public void longTracks$apply(SmartGrade grade) {
        if (longTracks$applied) return;
        length = grade.length;
        segments = (int)(length*2);
        float[] steps = new float[segments+1];
        Arrays.fill(steps, 1f);
        stepLUT = steps;
        longTracks$applied = true;
    }
}
