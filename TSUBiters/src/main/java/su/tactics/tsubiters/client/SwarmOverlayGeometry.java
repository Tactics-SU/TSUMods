package su.tactics.tsubiters.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;

/** Pixel geometry after Xaero has translated the pose to the rounded screen position of the dot. */
final class SwarmOverlayGeometry {
    static final int OUTER_RADIUS = 12;
    private static final int INNER_RADIUS = 10, SIDES = 32;
    private static final int RED = 0xfff12e37, RIM = 0xff1a1014;
    private static final float[] X = new float[SIDES], Y = new float[SIDES];

    static {
        for (int i = 0; i < SIDES; i++) {
            double angle = i * (2 * Math.PI / SIDES);
            X[i] = (float) Math.cos(angle);
            Y[i] = (float) -Math.sin(angle);
        }
    }

    private SwarmOverlayGeometry() {}

    static void paint(VertexConsumer out, Matrix4f pose, float depth, float x, float y, float pixels) {
        float inner = INNER_RADIUS * pixels, outer = OUTER_RADIUS * pixels;
        // RenderType.gui() takes quads. The rim and fill share an edge without overlapping.
        for (int i = 0; i < SIDES; i++) {
            int next = (i + 1) % SIDES;
            vertex(out, pose, depth, x, y, inner, i, RIM);
            vertex(out, pose, depth, x, y, outer, i, RIM);
            vertex(out, pose, depth, x, y, outer, next, RIM);
            vertex(out, pose, depth, x, y, inner, next, RIM);
        }
        // Each fill quad covers two adjacent triangles of the center fan.
        for (int i = 0; i < SIDES; i += 2) {
            out.addVertex(pose, x, y, depth).setColor(RED);
            vertex(out, pose, depth, x, y, inner, i, RED);
            vertex(out, pose, depth, x, y, inner, i + 1, RED);
            vertex(out, pose, depth, x, y, inner, (i + 2) % SIDES, RED);
        }
    }

    private static void vertex(VertexConsumer out, Matrix4f pose, float depth, float x, float y,
                               float radius, int side, int color) {
        out.addVertex(pose, x + X[side] * radius, y + Y[side] * radius, depth).setColor(color);
    }
}
