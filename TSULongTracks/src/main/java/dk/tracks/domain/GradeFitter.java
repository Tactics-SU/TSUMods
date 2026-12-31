package dk.tracks.domain;

import java.util.Optional;

/** Versioned fitting rules. Earlier versions reproduce the geometry of saved connections. */
public final class GradeFitter {
    private GradeFitter() {}

    public static Optional<SmartGrade> fit(GradeGeometry key) {
        return key.version() == 1 ? legacy((int) key.span(), key.drop()) : choose(key);
    }

    record Fit(int a, int b, int first, int last, double slope, double score) {}

    static int gcd(int a, int b) {
        while (b != 0) {
            int r = a % b;
            a = b;
            b = r;
        }
        return a;
    }

    private static Optional<SmartGrade> choose(GradeGeometry key) {
        // Fit integral tangent points, keeping the fractional XZ remainder
        // on the lower flat so neither the grade nor the radius changes.
        HorizontalTurn turn = key.shape().isEmpty() ? null : new HorizontalTurn(key.shape().get());
        double span = turn == null ? key.span() : turn.length();
        int d = (int) span, h = key.drop();
        if (d < 9 || h * 3 > span) {
            return Optional.empty();
        }
        GradeSettings s = key.settings();
        boolean modern = key.version() == 4;
        if (modern && s.preferred() != 0) {
            int p = s.preferred() == GradeSettings.FIVE_IN_32 ? 5 : 1;
            int q = p == 5 ? 32 : s.preferred();
            // The tangent meets each horizontal at half the bend width.
            // Round that offset up to a whole block, then center the profile.
            int half = (3 * s.radius() * p + 4 * q - 1) / (4 * q);
            int spare = d - h * q / p - 2 * half;
            if (h % p == 0 && spare >= 0 && h * q / p > 2 * half) {
                int periods = (half + q - 1) / q;
                // Short profiles only have integral points on the extended tangent.
                if (2 * periods * p >= h) {
                    periods = 0;
                }
                int a = half + periods * q, y = periods * p;
                return Optional.of(new SmartGrade(span, h, new Fit(a, a, y, y, (double) p / q, 0), 4, s, spare, turn));
            }
        }
        boolean old = key.version() == 2;
        // Widths fit inside the span, hence grade <= 2h/d.
        double maxDeficit =
                old ? 36 : Math.min(d * .5, Math.max(2 * s.minBend(), Math.max(16, 6.0 * s.radius() * h / d)));
        Fit best = null;
        // A symmetric bend of width w rises by grade*w/2. For a control
        // point (a,y) on the tangent this gives w=2*(a-y/grade).
        // Enumerate integral control points, never snap the actual bend.
        for (int rise = 1; rise <= h - 2; rise++) {
            int sideRise = h - rise;
            int minRun = Math.max(1, (int) Math.ceil((d - maxDeficit) * rise / h));
            int maxRun = (d - (modern ? 0 : s.minBend())) * rise / h;
            for (int run = minRun; run <= maxRun; run++) {
                double slope = (double) rise / run;
                double minWidth = Math.max(modern ? 0 : s.minBend(), 1.5 * s.radius() * slope);
                double maxWidth = Math.max(16, old ? Math.min(36, 2 * minWidth) : 2 * minWidth);
                double deficit = d - (double) h * run / rise;
                if (deficit < minWidth - 1e-9 || deficit > maxWidth + 1e-9 || slope > 1) {
                    continue;
                }
                int divisor = gcd(rise, run);
                int p = rise / divisor, q = run / divisor;
                double ideal = modern ? minWidth : Math.max(2.5, (s.factor() * s.radius() / 100.0) * slope);
                double base = 3 * Math.log(q) + (p == 1 ? 0 : 11 + Math.log(p)) + Math.abs(deficit - ideal) * .65;
                if (!modern && s.preferred() != 0 && (p != 1 || q != s.preferred())) {
                    base += 1000;
                }
                if (best != null && base >= best.score) {
                    continue;
                }
                // Moving a join by one rational period leaves the bend
                // unchanged. Only the first usable pair can maximize run.
                if (sideRise > 2 * (int) Math.ceil(maxWidth * slope / 2) + 2 * p) {
                    continue;
                }
                for (int y = 1; y < sideRise; y++) {
                    int z = sideRise - y;
                    double u = (double) y * run / rise, v = (double) z * run / rise;
                    int sum = d - run;
                    // Widths are positive, fit inside their respective roads
                    // and their sum is fixed. Closest to equality wins.
                    int lo = (int) Math.ceil(
                            Math.max(Math.max(u + minWidth / 2, sum - v - maxWidth / 2), sum - 2 * v) - 1e-9);
                    int hi = (int) Math.floor(
                            Math.min(Math.min(u + maxWidth / 2, sum - v - minWidth / 2), 2 * u) + 1e-9);
                    if (lo > hi) {
                        continue;
                    }
                    int a = Math.clamp(Math.round(u + deficit / 2), lo, hi);
                    int b = sum - a;
                    double imbalance = Math.abs((a - u) - (b - v)) * 2;
                    double score = base + .12 * sum + .35 * imbalance + .04 * Math.abs(a - b);
                    if (best == null || score < best.score) {
                        best = new Fit(a, b, y, z, slope, score);
                    }
                }
            }
        }
        if (best == null) {
            return Optional.empty();
        }
        if (!modern) {
            return Optional.of(new SmartGrade(d, h, best, key.version(), s));
        }
        double half = .75 * s.radius() * best.slope;
        int a = (int) Math.ceil(best.first / best.slope + half - 1e-9);
        int b = (int) Math.ceil(best.last / best.slope + half - 1e-9);
        return Optional.of(new SmartGrade(
                span, h, new Fit(a, b, best.first, best.last, best.slope, 0), 4, s, best.a + best.b - a - b, turn));
    }

    // Saved 0.2.0 curves must retain their exact profile.
    private static Optional<SmartGrade> legacy(int d, int h) {
        Fit best = null;
        // Enumerate integral joins. Bound the mean grade of each ramp so its
        // curvature never changes sign. Longer ramps soften steeper descents.
        int max = Math.min(d / 3, Math.max(32, (int) Math.ceil(2.0 * d / h)));
        double ideal = Math.max(13, Math.min(30, 42.0 * h / d));
        for (int a = 10; a <= max; a++) {
            for (int b = a; b <= max; b++) {
                int run = d - a - b;
                if (run < d / 3) {
                    continue;
                }
                // Each ramp rises at most 60% of the central grade, which is <= 1.
                int limit = Math.min(h - 2, (int) (.6 * a * Math.min(1, (double) h / run)));
                for (int y = 1; y <= limit; y++) {
                    int lo = Math.max(1, (int) Math.ceil(.4 * b * (h - y) / (run + .4 * b) - 1e-9));
                    int hi = Math.min(h - y - 1, (int) Math.floor(.6 * b * (h - y) / (run + .6 * b) + 1e-9));
                    for (int z = lo; z <= hi; z++) {
                        int rise = h - y - z;
                        double slope = (double) rise / run;
                        double r = y / (a * slope), s = z / (b * slope);
                        if (slope > 1 || Math.min(r, s) < .4 - 1e-9 || Math.max(r, s) > .6 + 1e-9) {
                            continue;
                        }
                        if (a < 28 * slope || b < 28 * slope) {
                            continue;
                        }
                        int divisor = gcd(run, rise);
                        int period = run / divisor;
                        // Prefer 1:N over more complex ratios when transitions are comparable.
                        double score = Math.abs(a - ideal) + Math.abs(b - ideal) + 1.5 * (b - a)
                                + 350 * ((r - .5) * (r - .5) + (s - .5) * (s - .5)) + 4 * Math.log(period)
                                + (rise == divisor ? 0 : 14 + Math.log((double) rise / divisor));
                        if (best == null || score < best.score) {
                            best = new Fit(a, b, y, z, slope, score);
                        }
                    }
                }
            }
        }
        return best == null ? Optional.empty() : Optional.of(new SmartGrade(d, h, best, 1, GradeSettings.V2));
    }
}
