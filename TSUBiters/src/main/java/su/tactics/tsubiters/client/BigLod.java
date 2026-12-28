package su.tactics.tsubiters.client;

/** Render-thread only. Uses the last completed frame, never the order of this frame's draws. */
final class BigLod {
    enum Quality { LOW, MEDIUM, HIGH }
    record Options(Quality maximum, boolean dynamic, int range, boolean adaptive, int fps) {}
    private Options options;
    private long previous, window;
    private int frames, visible, pressure;
    private double distanceScale = 1;
    private static final double[] SCALE = {1, .80, .62, .46, .32};

    void reset() {
        previous = window = 0;
        frames = visible = pressure = 0;
        distanceScale = 1;
    }

    void frame(long now, Options next) {
        if (!next.equals(options) || previous == 0 || now <= previous || now - previous > 1_000_000_000L) {
            reset();
            options = next;
            previous = window = now;
            return;
        }
        previous = now;
        if (next.dynamic && next.adaptive && visible > 0) {
            frames++;
            long elapsed = now - window;
            if (elapsed >= 750_000_000L) {
                double ratio = frames * 1e9 / elapsed / next.fps;
                if (ratio < .88) pressure = Math.min(pressure + 1, SCALE.length - 1);
                else if (ratio >= .97) pressure = Math.max(pressure - 1, 0);
                window = now;
                frames = 0;
            }
        } else {
            window = now;
            frames = pressure = 0;
        }
        // Bound detail in large crowds even if FPS feedback is disabled.
        double budget = Math.min(1, Math.sqrt(64.0 / Math.max(1, visible)));
        distanceScale += (budget * SCALE[pressure] - distanceScale) * .15;
        visible = 0;
    }

    Quality choose(double distanceSquared, double projectionY, Quality last) {
        if (options == null) return Quality.MEDIUM;
        visible++;
        if (!options.dynamic || options.maximum == Quality.LOW) return options.maximum;
        // Relative projected height of BIG. At 70 degrees, 100%: 12 and 48 blocks.
        double scale = options.range * .01 * Math.abs(projectionY) * .70020754 * distanceScale;
        double near = Math.max(4, 12 * scale) * (last == Quality.HIGH ? 1.10 : 1);
        double far = Math.max(10, 48 * scale) * (last != null && last != Quality.LOW ? 1.10 : 1);
        if (options.maximum == Quality.HIGH && distanceSquared <= near * near) return Quality.HIGH;
        return distanceSquared <= far * far ? Quality.MEDIUM : Quality.LOW;
    }
}
