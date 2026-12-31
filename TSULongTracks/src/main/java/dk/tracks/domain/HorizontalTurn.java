package dk.tracks.domain;

import java.util.Optional;

import java.util.Arrays;
import net.minecraft.world.phys.Vec3;

/** Create cubic in XZ relative to the upper endpoint, also usable in local render coordinates. */
public final class HorizontalTurn {
    public record Shape(Vec3 p, Vec3 q, Vec3 end) {}

    public static Optional<Shape> shape(Vec3 delta, Vec3 from, Vec3 to, double handle) {
        Vec3 end = new Vec3(delta.x, 0, delta.z);
        Vec3 p = from.normalize().scale(handle);
        Vec3 q = end.add(to.normalize().scale(handle));
        // Reject degenerate or backtracking control polygons.
        if (!(handle > 0 && p.dot(end) > 0 && end.subtract(q).dot(end) > 0 && q.subtract(p).dot(end) > 0)) {
            return Optional.empty();
        }
        return Optional.of(new Shape(p, q, end));
    }

    private static final int STEPS = 512;
    private final double[] distances = new double[STEPS + 1];
    private final Vec3 p, q, end, middle, last;
    final Shape shape;

    HorizontalTurn(Shape shape) {
        this.shape = shape;
        p = shape.p;
        q = shape.q;
        end = shape.end;
        middle = q.subtract(p);
        last = end.subtract(q);
        // Simpson integration of the horizontal speed, independent of elevation.
        double previous = tangent(0).length();
        for (int i = 1; i <= STEPS; i++) {
            double next = tangent((double) i / STEPS).length();
            distances[i] = distances[i - 1] + (previous + 4 * tangent((i - .5) / STEPS).length() + next) / (6 * STEPS);
            previous = next;
        }
    }

    double length() {
        return distances[STEPS];
    }

    Vec3 position(double u) {
        double v = 1 - u;
        return p.scale(3 * v * v * u).add(q.scale(3 * v * u * u)).add(end.scale(u * u * u));
    }

    Vec3 tangent(double u) {
        double v = 1 - u;
        return p.scale(3 * v * v).add(middle.scale(6 * v * u)).add(last.scale(3 * u * u));
    }

    double parameter(double distance) {
        if (distance <= 0) {
            return 0;
        }
        if (distance >= length()) {
            return 1;
        }
        int index = Arrays.binarySearch(distances, distance);
        if (index >= 0) {
            return (double) index / STEPS;
        }
        int i = -index - 2;
        double width = distances[i + 1] - distances[i];
        double t = (distance - distances[i]) / width;
        // Cubic Hermite interpolation of u(s), with du/ds = 1 / speed.
        double a = (double) i / STEPS, b = (double) (i + 1) / STEPS;
        return a + (b - a) * t * t * (3 - 2 * t)
                + width * t * (1 - t) * ((1 - t) / tangent(a).length() - t / tangent(b).length());
    }
}
