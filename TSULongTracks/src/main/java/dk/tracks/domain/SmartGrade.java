package dk.tracks.domain;

import dk.tracks.domain.GradeFitter.Fit;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.world.phys.Vec3;

/**
 * One profile per span/drop. Always plan from the upper end so reversing
 * a connection cannot swap unequal transitions or change a rounding decision.
 */
public final class SmartGrade {
    public final int drop, entrance, before, version;
    public final double span, exit, after;
    private final int first, last;
    public final GradeSettings settings;
    public final double grade, length;
    private final Ramp top, bottom;
    private final double straightScale;
    private final HorizontalTurn turn;

    public Optional<HorizontalTurn.Shape> turnShape() {
        return turn == null ? Optional.empty() : Optional.of(turn.shape);
    }

    public int firstDrop() {
        return first;
    }

    public int lastDrop() {
        return last;
    }

    public int middleRun() {
        return (int) Math.round(span - entrance - exit);
    }

    public int middleDrop() {
        return drop - firstDrop() - lastDrop();
    }

    public String ratio() {
        int divisor = GradeFitter.gcd(middleDrop(), middleRun());
        return (middleDrop() / divisor) + ":" + (middleRun() / divisor);
    }

    public double entryBend() {
        return top.width;
    }

    public double exitBend() {
        return bottom.width;
    }

    // y'' <= 1.5 * grade / width for symmetric smoothstep. This also
    // bounds geometric curvature, including the horizontal joins.
    public static double minimumBend(double grade) {
        return 1.5 * GradeSettings.DEFAULT.radius() * grade;
    }

    SmartGrade(int d, int h, Fit fit, int version, GradeSettings settings) {
        this(d, h, fit, version, settings, 0, null);
    }

    SmartGrade(double d, int h, Fit fit, int version, GradeSettings settings, int spare, HorizontalTurn turn) {
        this.turn = turn;
        before = spare / 2;
        after = spare - before + (d - Math.floor(d));
        this.settings = settings;
        this.version = version;
        first = fit.first();
        last = fit.last();
        span = d;
        drop = h;
        entrance = fit.a() + before;
        exit = fit.b() + after;
        grade = fit.slope();
        top = version == 1 ? new Ramp(entrance, first, grade) : bend(fit.a(), first, grade);
        bottom = version == 1 ? new Ramp(exit, last, grade) : bend(fit.b(), last, grade);
        straightScale = Math.hypot(1, grade);
        length = before + after + top.length + (d - before - after - top.width - bottom.width) * straightScale
                + bottom.length;
    }

    private static Ramp bend(int run, int rise, double grade) {
        double half = run - rise / grade;
        return new Ramp(2 * half, half * grade, grade);
    }

    // t is fraction of travelled distance, not horizontal distance. Create's
    // train, sleeper iterator, pavement and ghost use the same mapping.
    public Vec3 sample(Vec3 a, Vec3 b, double t, boolean derivative) {
        boolean reverse = a.y < b.y;
        Vec3 high = reverse ? b : a, low = reverse ? a : b;
        double distance = length * (reverse ? 1 - t : t);
        double x, y, slope;
        if (distance < before) {
            x = distance;
            y = 0;
            slope = 0;
        } else if (length - distance < after) {
            x = span - (length - distance);
            y = drop;
            slope = 0;
        } else if (distance < before + top.length) {
            x = top.run(distance - before);
            y = top.height(x);
            slope = top.slope(x);
            x += before;
        } else if (length - distance < after + bottom.length) {
            double u = bottom.run(length - distance - after);
            x = span - after - u;
            y = drop - bottom.height(u);
            slope = bottom.slope(u);
        } else {
            x = before + top.width + (distance - before - top.length) / straightScale;
            y = top.rise + grade * (x - before - top.width);
            slope = grade;
        }
        if (turn != null) {
            double u = turn.parameter(x);
            if (!derivative) {
                return high.add(turn.position(u)).add(0, -y, 0);
            }
            return turn.tangent(u).normalize().add(0, -slope, 0).normalize().scale(reverse ? -length : length);
        }
        double dx = (low.x - high.x) / span, dz = (low.z - high.z) / span;
        if (derivative) {
            return new Vec3(dx, -slope, dz).normalize().scale(reverse ? -length : length);
        }
        return high.add(dx * x, -y, dz * x);
    }

    private static final class Ramp {
        final double width, rise, grade, bias, length;

        final double[] distances;

        Ramp(double width, double rise, double grade) {
            this.width = width;
            this.rise = rise;
            this.grade = grade;
            double mean = rise / (width * grade);
            bias = 30 * (mean - .5);
            distances = new double[(int) Math.ceil(width * 16) + 1];
            double step = width / (distances.length - 1);
            double previous = 0;
            for (int i = 1; i < distances.length; i++) {
                double y = height(i * step);
                distances[i] = distances[i - 1] + Math.hypot(step, y - previous);
                previous = y;
            }
            length = distances[distances.length - 1];
        }

        // Integral of smoothstep plus a bounded bias. For |bias| <= 3,
        // slope is monotone and curvature is zero at both join points.
        double height(double x) {
            double u = x / width;
            return grade * width * u * u * u * (1 - u / 2 + bias * (1d / 3 - u / 2 + u * u / 5));
        }

        double slope(double x) {
            double u = x / width;
            return grade * u * u * (3 - 2 * u + bias * (1 - u) * (1 - u));
        }

        double run(double distance) {
            if (distance <= 0) {
                return 0;
            }
            if (distance >= length) {
                return width;
            }
            int index = Arrays.binarySearch(distances, distance);
            if (index >= 0) {
                return index * width / (distances.length - 1);
            }
            int i = -index - 2;
            return (i + (distance - distances[i]) / (distances[i + 1] - distances[i])) * width / (distances.length - 1);
        }
    }
}
