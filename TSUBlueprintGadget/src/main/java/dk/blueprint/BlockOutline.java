package dk.blueprint;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.core.BlockPos;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Каркас ячейки в проекции камеры. Привязка видна даже внутри постройки и в воздухе. */
final class BlockOutline {
    private static final float OVERLAY_Z = 520;

    static void draw(VertexConsumer lines, Matrix4f camera, BlockPos pos, int color) {
        box(lines, camera, pos, pos, color);
    }

    static void box(VertexConsumer lines, Matrix4f camera, BlockPos pos, BlockPos max, int color) {
        // Биты номера вершины задают смещение по X, Y, Z. Смена одного бита даёт ребро.
        var corners = new Vector3f[8];
        for (int i = 0; i < 8; i++) {
            corners[i] = camera.transformPosition(new Vector3f(
                    (i & 1) == 0 ? pos.getX() : max.getX() + 1,
                    (i & 2) == 0 ? pos.getY() : max.getY() + 1,
                    (i & 4) == 0 ? pos.getZ() : max.getZ() + 1));
        }

        // В ортографической проекции три дальних ребра сходятся в самой дальней вершине.
        int far = (camera.m02() < 0 ? 1 : 0) | (camera.m12() < 0 ? 2 : 0) | (camera.m22() < 0 ? 4 : 0);
        for (int axis = 1; axis <= 4; axis <<= 1)
            edge(lines, corners[far], corners[far ^ axis], .45f, (color & 0xffffff) | 0x80000000);

        // Общая тёмная обводка сохраняет контраст на снегу и светлых текстурах.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 8; i++) {
                for (int axis = 1; axis <= 4; axis <<= 1) {
                    if ((i & axis) != 0 || i == far || (i | axis) == far) continue;
                    edge(lines, corners[i], corners[i | axis], pass == 0 ? 1.15f : .65f,
                            pass == 0 ? 0xff10202b : color);
                }
            }
        }
    }

    // Соседние стороны сливаются в отрезки. Вырезы дают собственные контуры.
    record Segment(int x, int z, int endX, int endZ) {
        void draw(VertexConsumer lines, Matrix4f camera, BlockPos min, int layer) {
            float y = min.getY() + layer + .5f;
            var a = camera.transformPosition(new Vector3f(min.getX() + x, y, min.getZ() + z));
            var b = camera.transformPosition(new Vector3f(min.getX() + endX, y, min.getZ() + endZ));
            edge(lines, a, b, 1.15f, 0xee10202b);
            edge(lines, a, b, .6f, 0xffffce82);
        }
    }

    static java.util.List<Segment> slice(PreviewSelection selection, int layer) {
        var grid = selection.grid();
        var cells = new java.util.BitSet(grid.plane());
        for (int i = 0; i < grid.plane(); i++)
            if (selection.result(i + layer * grid.plane(), null) != PreviewSelection.Cell.SKIP) cells.set(i);
        var edges = new java.util.ArrayList<Segment>();
        for (boolean across : new boolean[]{true, false}) {
            int length = across ? grid.width() : grid.depth();
            int rows = across ? grid.depth() : grid.width();
            int stride = across ? grid.width() : 1;
            for (int row = 0; row <= rows; row++) {
                int start = -1;
                for (int i = 0; i <= length; i++) {
                    int index = row * stride + i * (across ? 1 : grid.width());
                    boolean boundary = i < length && ((row > 0 && cells.get(index - stride))
                            != (row < rows && cells.get(index)));
                    if (boundary && start < 0) start = i;
                    if (!boundary && start >= 0) {
                        edges.add(across ? new Segment(start, row, i, row) : new Segment(row, start, row, i));
                        start = -1;
                    }
                }
            }
        }
        return edges;
    }

    // Узкая полоса вокруг проекции ребра. Ребро вдоль луча зрения вырождается в точку.
    static void edge(VertexConsumer lines, Vector3f a, Vector3f b, float radius, int color) {
        float dx = b.x - a.x, dy = b.y - a.y;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length < .01f) return;
        float x = radius * dx / length, y = radius * dy / length;
        lines.addVertex(a.x - x + y, a.y - y - x, OVERLAY_Z).setColor(color);
        lines.addVertex(a.x - x - y, a.y - y + x, OVERLAY_Z).setColor(color);
        lines.addVertex(b.x + x - y, b.y + y + x, OVERLAY_Z).setColor(color);
        lines.addVertex(b.x + x + y, b.y + y - x, OVERLAY_Z).setColor(color);
    }
}
