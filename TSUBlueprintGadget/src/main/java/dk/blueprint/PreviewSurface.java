package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * У ортографической камеры видны до трёх граней куба. Набор кандидатов меняется при переходе через
 * ось или изменении чертежа.
 */
final class PreviewSurface {
    private final List<StatePos> candidates = new ArrayList<>();
    private final List<StatePos> facing = new ArrayList<>();
    private byte[] faces;
    private int lastView;

    // Фон панели находится на Z = 0, контуры выделения на Z = 520.
    // При любом повороте глубина модели ограничена её пространственной диагональю.
    // Оставляем запас для выступающих деталей и задаём масштаб Z до поворота камеры.
    static void scaleProjection(Matrix4f matrix, float zoomScale, int dx, int dy, int dz) {
        float diagonal = (float) Math.sqrt((double) dx * dx + (double) dy * dy + (double) dz * dz);
        float depthScale = Math.min(zoomScale, 240f / (diagonal + 2f));
        matrix.translate(0, 0, 150).scale(zoomScale, zoomScale, depthScale);
    }

    void invalidate() {
        faces = null;
        candidates.clear();
        facing.clear();
        lastView = 0;
    }

    List<StatePos> forView(List<StatePos> cells, Matrix4f matrix, BlockGetter world) {
        if (cells.size() <= 4096) return cells;
        if (faces == null) index(cells, world);
        int view =
                (matrix.m02() < 0 ? 1 : 2)
                        | (matrix.m12() < 0 ? 4 : 8)
                        | (matrix.m22() < 0 ? 16 : 32);
        if (view != lastView) {
            facing.clear();
            for (int i = 0; i < candidates.size(); i++)
                if ((faces[i] & view) != 0) facing.add(candidates.get(i));
            lastView = view;
        }
        return facing;
    }

    private void index(List<StatePos> cells, BlockGetter world) {
        var solid = new LongOpenHashSet(cells.size());
        var opaque = new HashMap<BlockState, Boolean>();
        for (var cell : cells)
            if (opaque.computeIfAbsent(cell.state, state -> state.isSolidRender(world, cell.pos)))
                solid.add(cell.pos.asLong());
        faces = new byte[cells.size()];
        for (var cell : cells) {
            var p = cell.pos;
            int mask = 63;
            if (solid.contains(p.asLong())) {
                int x = p.getX(), y = p.getY(), z = p.getZ();
                if (solid.contains(BlockPos.asLong(x - 1, y, z))) mask &= ~1;
                if (solid.contains(BlockPos.asLong(x + 1, y, z))) mask &= ~2;
                if (solid.contains(BlockPos.asLong(x, y - 1, z))) mask &= ~4;
                if (solid.contains(BlockPos.asLong(x, y + 1, z))) mask &= ~8;
                if (solid.contains(BlockPos.asLong(x, y, z - 1))) mask &= ~16;
                if (solid.contains(BlockPos.asLong(x, y, z + 1))) mask &= ~32;
            }
            if (mask == 0) continue;
            faces[candidates.size()] = (byte) mask;
            candidates.add(cell);
        }
    }
}
