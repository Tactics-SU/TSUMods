package dk.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;

/** Inclusive corners. Preserve the order of the original clicks on each axis, even at width one. */
record CopyBounds(BlockPos start, BlockPos end) {
    int size(Direction.Axis axis) {
        return 1 + Math.abs(start.get(axis) - end.get(axis));
    }

    long volume() {
        return (long)size(Direction.Axis.X) * size(Direction.Axis.Y) * size(Direction.Axis.Z);
    }

    // BG2 1.3.9 checks coordinate differences and then counts the inclusive positions.
    boolean fits() {
        for (var axis : Direction.Axis.values()) if (size(axis) > 501) return false;
        return volume() <= 100_000;
    }

    CopyBounds move(CopyBounds original, Direction face, int step) {
        var axis = face.getAxis();
        if (size(axis) + step < 1) return this;
        boolean startHigh = original.start.get(axis) > original.end.get(axis);
        return startHigh == (face.getAxisDirection() == Direction.AxisDirection.POSITIVE)
                ? new CopyBounds(start.relative(face, step), end)
                : new CopyBounds(start, end.relative(face, step));
    }

    static Direction forward(float yaw, Direction previous) {
        // Keep a small dead band around diagonal headings while dragging the view.
        if (previous != null && Math.abs(Mth.wrapDegrees(yaw - previous.toYRot())) < 49) return previous;
        return Direction.fromYRot(yaw);
    }
}
