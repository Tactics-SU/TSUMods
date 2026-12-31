package dk.tracks.domain;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Canonical inputs for one profile. Absolute coordinates and placement limits do not affect its shape. */
public record GradeGeometry(int version, double span, int drop, GradeSettings settings,
        Optional<HorizontalTurn.Shape> shape) {
    public GradeGeometry {
        if (version < 1 || version > 4 || settings.maxDistance() != 0
                || drop < 3 || drop > GradeSettings.MAX_DISTANCE
                || (shape.isEmpty() ? !(span >= 9 && span <= GradeSettings.MAX_DISTANCE) : version != 4 || span != 0)) {
            throw new IllegalArgumentException("Invalid grade geometry");
        }
    }

    public static boolean isTurn(Vec3 start, Vec3 end, Vec3 from, Vec3 to, int version,
            GradeSettings settings, BlockPos first, BlockPos second) {
        double drop = Math.abs(start.y - end.y);
        if (version != 4 || from.y != 0 || to.y != 0 || drop < 3 || drop > GradeSettings.MAX_DISTANCE
                || drop != Math.rint(drop)
                || !settings.geometry().permits(first, second)) {
            return false;
        }
        double cosine = -from.normalize().dot(to.normalize());
        return Math.abs(cosine) < 1e-6 || Math.abs(cosine - Math.sqrt(.5)) < 1e-6;
    }

    public static Optional<GradeGeometry> turn(Vec3 start, Vec3 end, Vec3 from, Vec3 to,
            double handle, GradeSettings settings) {
        double drop = start.y - end.y;
        if (drop < 3 || drop > GradeSettings.MAX_DISTANCE || drop != Math.rint(drop)) {
            return Optional.empty();
        }
        return HorizontalTurn.shape(end.subtract(start), from, to, handle)
                .map(shape -> new GradeGeometry(4, 0, (int) drop, settings.modern().geometry(), Optional.of(shape)));
    }

    public static Optional<GradeGeometry> straight(Vec3 a, Vec3 b, Vec3 from, Vec3 to,
            int version, GradeSettings settings) {
        if (version < 1 || version > 4) {
            return Optional.empty();
        }
        Vec3 delta = b.subtract(a);
        double run = delta.horizontalDistance(), rise = Math.abs(delta.y);
        boolean diagonal = delta.x != 0 && delta.z != 0;
        if (diagonal && (version != 4 || Math.abs(delta.x) != Math.abs(delta.z))) {
            return Optional.empty();
        }
        // Create starts at the block edge (corner on a diagonal).
        double steps = diagonal ? Math.abs(delta.x) : run;
        double centersSquared = (diagonal ? 2 : 1) * (steps + 1) * (steps + 1);
        if ((version == 1 && run < 47) || run < 9 || run > GradeSettings.MAX_DISTANCE || rise < 3 || rise * 3 > run
                || centersSquared + rise * rise > GradeSettings.MAX_CHORD_SQUARED
                || steps != Math.rint(steps) || rise != Math.rint(rise)) {
            return Optional.empty();
        }
        Vec3 axis = new Vec3(delta.x / run, 0, delta.z / run);
        if (!from.closerThan(axis, 1e-6) || !to.closerThan(axis.scale(-1), 1e-6)) {
            return Optional.empty();
        }
        GradeSettings geometry = switch (version) {
            case 1, 2 -> GradeSettings.V2;
            case 3 -> settings.geometry();
            default -> settings.modern().geometry();
        };
        return Optional.of(new GradeGeometry(version, run, (int) rise, geometry, Optional.empty()));
    }
}
