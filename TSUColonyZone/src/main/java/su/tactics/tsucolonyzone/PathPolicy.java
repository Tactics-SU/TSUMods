package su.tactics.tsucolonyzone;

import com.minecolonies.api.entity.citizen.AbstractEntityCitizen;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class PathPolicy {
    // Navigator steering does not stay exactly on the segment: on the target pack it clipped a
    // corner for one tick when the route used the immediately adjacent block-centered lane.
    private static final double STEERING_MARGIN = 0.25;
    private static final double STEP_RISE = 0.3;

    private PathPolicy() {}

    /** The path worker receives just these immutable values, never a world or mutable SavedData. */
    public record Snapshot(List<AABB> volumes, double radius, double height) {
        public static final Snapshot EMPTY = new Snapshot(List.of(), 0, 0);

        public boolean permitsNode(int x, int y, int z, int nextX, int nextY, int nextZ) {
            // Corrected MineColonies nodes denote block-centered feet. Budget for the arc of an
            // upward step, in addition to the complete swept width/height of the adjusted edge.
            return permits(x + 0.5, y, z + 0.5, nextX + 0.5, nextY, nextZ + 0.5, nextY > y ? STEP_RISE : 0, STEERING_MARGIN);
        }
        private boolean permits(double x,double y,double z, double nx,double ny,double nz, double rise, double margin) {
            if (volumes.isEmpty()) return true;
            double minX = Math.min(x, nx) - radius, maxX = Math.max(x, nx) + radius;
            double minZ = Math.min(z, nz) - radius, maxZ = Math.max(z, nz) + radius;
            double minY = Math.min(y, ny), maxY = Math.max(y, ny) + height + rise;
            for (AABB box : volumes) {
                if (maxY <= box.minY || minY >= box.maxY || outside(box, minX, maxX, minZ, maxZ, margin)) continue;
                boolean startSameHeight = y + height > box.minY && y < box.maxY;
                boolean startInside = startSameHeight && !outside(box, x - radius, x + radius, z - radius, z + radius, 0);
                if (startInside) continue; // Exemption only for this volume, not for overlapping neighbors.
                if (!outside(box, minX, maxX, minZ, maxZ, 0)) return false;
                // A planner starting in the steering margin must be able to leave it, but even
                // there an edge touching the actual volume is never exempted by the margin.
                if (!startSameHeight || outside(box, x - radius, x + radius, z - radius, z + radius, margin)) return false;
            }
            return true;
        }
        private static boolean outside(AABB box, double minX, double maxX, double minZ, double maxZ, double margin) {
            return maxX <= box.minX - margin || minX >= box.maxX + margin ||
                maxZ <= box.minZ - margin || minZ >= box.maxZ + margin;
        }
    }

    static boolean blocksRemainingPath(Path path, Vec3 feet, double radius, double height, AABB volume) {
        if (path == null) return false;
        // Begin at the actual feet, not the last (already traversed) node.
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            var node = path.getNode(i);
            var next = new Vec3(node.x + 0.5, node.y, node.z + 0.5);
            boolean sameHeight = feet.y + height > volume.minY && feet.y < volume.maxY;
            if (!(sameHeight && overlapsXZ(volume, feet, radius))) {
                double stepHeight = height + (next.y > feet.y ? STEP_RISE : 0);
                // Use the planner's width, height, step-rise and escape budgets, but test
                // the segment itself rather than the unused corners of its sweep box.
                if (crosses(volume, feet, next, radius, stepHeight) ||
                    (!(sameHeight && overlapsXZ(volume, feet, radius + STEERING_MARGIN)) &&
                        crosses(volume, feet, next, radius + STEERING_MARGIN, stepHeight))) return true;
            }
            feet = next;
        }
        return false;
    }

    private static boolean overlapsXZ(AABB volume, Vec3 p, double padding) {
        return p.x > volume.minX - padding && p.x < volume.maxX + padding &&
            p.z > volume.minZ - padding && p.z < volume.maxZ + padding;
    }

    private static boolean crosses(AABB box, Vec3 a, Vec3 b, double padding, double height) {
        double minX = box.minX - padding, maxX = box.maxX + padding;
        double minY = box.minY - height, maxY = box.maxY;
        double minZ = box.minZ - padding, maxZ = box.maxZ + padding;
        if (disjoint(a.x, b.x, minX, maxX) || disjoint(a.y, b.y, minY, maxY) || disjoint(a.z, b.z, minZ, maxZ)) return false;
        // Intersect open intervals in the segment parameter (touching a boundary alone is not a hit).
        double enter = Math.max(entry(a.x, b.x, minX, maxX), Math.max(entry(a.y, b.y, minY, maxY), entry(a.z, b.z, minZ, maxZ)));
        double exit = Math.min(exit(a.x, b.x, minX, maxX), Math.min(exit(a.y, b.y, minY, maxY), exit(a.z, b.z, minZ, maxZ)));
        return Math.max(0, enter) < Math.min(1, exit);
    }

    private static boolean disjoint(double a, double b, double min, double max) {
        return Math.max(a, b) <= min || Math.min(a, b) >= max;
    }
    private static double entry(double a, double b, double min, double max) {
        return a == b ? 0 : ((b > a ? min : max) - a) / (b - a);
    }
    private static double exit(double a, double b, double min, double max) {
        return a == b ? 1 : ((b > a ? max : min) - a) / (b - a);
    }

    public static Snapshot capture(ServerLevel level, AbstractEntityCitizen citizen) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("MineColonies submitted citizen path off server thread");
        var volumes = ZoneStore.get(level).pathVolumes();
        return volumes.isEmpty() ? Snapshot.EMPTY : new Snapshot(volumes, citizen.getBbWidth() / 2.0, citizen.getBbHeight());
    }

    public static boolean permitsStuckTeleport(Mob mob, double x, double y, double z) {
        if (!(mob instanceof AbstractEntityCitizen citizen) || !(mob.level() instanceof ServerLevel level)) return true;
        var boxes = ZoneStore.get(level).pathVolumes();
        if (boxes.isEmpty()) return true;
        // Reject landings inside any zone and conservatively reject jumps over zones.
        double sx = citizen.getX(), sy = citizen.getY(), sz = citizen.getZ();
        AABB destination = citizen.getBoundingBox().move(x - sx, y - sy, z - sz);
        for (AABB box : boxes) if (box.intersects(destination)) return false;
        return new Snapshot(boxes, citizen.getBbWidth() / 2.0, citizen.getBbHeight()).permits(sx,sy,sz,x,y,z,0,0);
    }
}
