package dk.blueprint;

import static dk.blueprint.UiFrame.tr;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/** Ортографическая камера. Рендер и выбор мышью используют одну матрицу и один набор блоков. */
final class ModelView {

    private final PreviewSelection selection;
    private final UiFrame ui;
    private final Minecraft minecraft = Minecraft.getInstance();
    private final Font font = minecraft.font;

    ModelView(UiFrame ui, PreviewSelection selection) {
        this.ui = ui;
        this.selection = selection;
    }

    private final PreviewSurface surface = new PreviewSurface();
    private float zoom = 1, yaw = 35, pitch = 28, panX, panY;
    private long revision = -1;
    private boolean outlines = true;
    private int sliceY = -1;
    private List<BlockOutline.Segment> contour = List.of();

    void reset() {
        zoom = 1;
        yaw = 35;
        pitch = 28;
        panX = panY = 0;
    }

    void drag(int key, double dx, double dy) {
        if (key == 0) {
            yaw += dx;
            pitch += dy;
        } else {
            panX += dx;
            panY += dy;
        }
    }

    void zoom(double dy) {
        zoom = Math.clamp(zoom * (float) Math.pow(1.15, dy), .1f, 12f);
    }

    void draw(
            GuiGraphics g,
            int top,
            int previewLeft,
            int previewRight,
            int panelBottom,
            int statusLeft, int statusY, int layer) {
        if (layer != sliceY || revision != selection.revision()) {
            sliceY = layer;
            contour = layer < 0 ? List.of() : BlockOutline.slice(selection, layer);
        }
        if (revision != selection.revision()) {
            surface.invalidate();
            revision = selection.revision();
        }
        var min = selection.min();
        var max = selection.max();
        int dx = max.getX() - min.getX() + 1,
                dy = max.getY() - min.getY() + 1,
                dz = max.getZ() - min.getZ() + 1;
        float scale =
                zoom
                        * (selection.rails() != null ? .56f : selection.originalSize() > 4096 ? .65f : .72f)
                        * Math.min(previewRight - previewLeft, panelBottom - 45 - top)
                        / Math.max(dx, Math.max(dy, dz));
        g.enableScissor(
                previewLeft,
                top,
                previewRight,
                panelBottom - 45);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(
                (previewLeft + previewRight) / 2f + panX,
                (top + panelBottom - 45) / 2f + panY,
                0);
        // Сжатие глубины относится к проекции, а не к нормалям освещения блоков.
        pose.scale(1, -1, 1);
        PreviewSurface.scaleProjection(pose.last().pose(), scale, dx, dy, dz);
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.translate(-min.getX() - dx * .5, -min.getY() - dy * .5, -min.getZ() - dz * .5);
        var buffers = minecraft.renderBuffers().bufferSource();
        var drawn = surface.forView(selection.visible(), pose.last().pose(), minecraft.level);
        int stride = Math.max(1, (drawn.size() + 16383) / 16384);
        var transform = pose.last().pose();
        BlockPos hovered = null;
        if (ui.interactive
                && ui.mouseX > previewLeft + 3
                && ui.mouseX < previewRight - 3
                && ui.mouseY >= top
                && ui.mouseY < panelBottom - 45) {
            var picked = pickCell(drawn, transform, stride);
            if (picked != null) {
                ui.bindCell(selection, picked);
                if (!selection.focus().isEmpty() || Screen.hasAltDown()) hovered = picked.pos;
            }
        }
        for (int i = 0; i < drawn.size(); i += stride) {
            var pos = drawn.get(i);
            pose.pushPose();
            pose.translate(pos.pos.getX(), pos.pos.getY(), pos.pos.getZ());
            if (pos instanceof FillCell marker)
                FillMarker.draw(marker, pose, buffers.getBuffer(RenderType.solid()), OverlayTexture.NO_OVERLAY);
            else {
                // Water has no baked block model. Use a blue volume only in the library.
                var display = pos.state.is(net.minecraft.world.level.block.Blocks.WATER)
                        ? net.minecraft.world.level.block.Blocks.LIGHT_BLUE_CONCRETE.defaultBlockState() : pos.state;
                minecraft
                    .getBlockRenderer()
                    .renderSingleBlock(
                            display, pose, buffers, 15728880, OverlayTexture.NO_OVERLAY,
                            DecorModels.model(pos, net.neoforged.neoforge.client.model.data.ModelData.EMPTY),
                            null);
            }
            pose.popPose();
        }
        if (selection.rails() != null)
            RailRenderer.draw(selection.rails(), minecraft.level, pose, buffers);
        buffers.endBatch();
        // Проецируем до снятия матрицы камеры. Толщину задаём в координатах интерфейса.
        var lines = buffers.getBuffer(RenderType.gui());
        var pivot = selection.pivot();
        if (outlines) BlockOutline.box(lines, transform, min, max, 0xaaa9c7da);
        if (outlines && contour.size() <= 8192)
            for (var edge : contour) edge.draw(lines, transform, min, layer);
        BlockOutline.draw(lines, transform, pivot, 0xff42ffe0);
        if (hovered != null && !hovered.equals(pivot))
            BlockOutline.draw(lines, transform, hovered, 0xffffca59);
        int axisX = previewRight - 28, axisY = top + 28;
        var origin = new Vector3f(axisX, axisY, 0);
        var endpoints = new Vector3f[3];
        int[] colors = {0xffff907e, 0xff8bf2ad, 0xff86d3ff};
        for (int i = 0; i < 3; i++) {
            var vector = new Vector3f().setComponent(i, 1);
            transform.transformDirection(vector);
            endpoints[i] = vector.mul(18 / scale).add(origin);
            BlockOutline.edge(lines, origin, endpoints[i], .7f, colors[i]);
        }
        buffers.endBatch(RenderType.gui());
        pose.popPose();
        pose.pushPose();
        pose.translate(0, 0, 525);
        for (int i = 0; i < 3; i++) {
            var p = endpoints[i];
            g.drawCenteredString(font, "XYZ".substring(i, i + 1), Math.round(p.x), Math.round(p.y) - 4, colors[i]);
        }
        pose.popPose();
        g.disableScissor();
        if (outlines && layer >= 0) {
            String label = "Y=" + layer + " · " + tr(contour.size() <= 8192 ? "areaContour" : "layers");
            int length = Math.min(previewRight - previewLeft - 62, font.width(label) + 8);
            g.fill(previewLeft + 5, top + 2, previewLeft + 5 + length, top + 15, 0xdd101923);
            g.drawString(font, ui.fit(label, length - 8), previewLeft + 9, top + 5, 0xffffce82);
        }
        String hint = dx + "×" + dy + "×" + dz + " · " + selection.size();
        if (selection.restoring()) hint = tr("omittedCells") + " (" + selection.omittedCount() + ")";
        else if (stride > 1) hint = tr("sampled") + " · " + hint;
        else if (!selection.focus().isEmpty())
            hint = tr("includedCells") + " (" + selection.visible().size() + ")";
        int button = Math.min(80, font.width(tr("outlines")) + 20);
        ui.tab(g, statusLeft, statusY, button, (outlines ? "✓ " : "") + tr("outlines"), null, outlines, () -> outlines = !outlines);
        ui.hint(statusLeft, statusY, button, tr("outlinesHint"));
        statusLeft += button + 4;
        int right = previewRight - 28;
        int room = right - statusLeft;
        String percent = " · " + Math.round(zoom * 100) + "%";
        ui.hint(statusLeft, statusY, room, hint + percent + "\n" + tr("cameraHint"));
        if (font.width(hint) > room && selection.focus().isEmpty()) hint = dx + "×" + dy + "×" + dz;
        if (font.width(hint + percent) <= room) hint += percent;
        String label = ui.fit(hint, room);
        g.drawString(font, label, right - font.width(label), statusY + 5, 0xffb2c9dc);
        PanelIcon.RESET.button(ui, g, previewRight - 23, statusY + 1, 19, this::reset);
    }

    // Обратная матрица переводит курсор в координаты модели. Из пересечений берём ближайшее.
    private StatePos pickCell(List<StatePos> drawn, Matrix4f transform, int stride) {
        var inverse = new Matrix4f(transform).invert();
        var origin =
                inverse.transformPosition(new Vector3f(ui.mouseX + .5f, ui.mouseY + .5f, 300));
        var ray = inverse.transformDirection(new Vector3f(0, 0, -1)).normalize();
        var hit = new org.joml.Vector2f();
        StatePos picked = null;
        float nearest = Float.POSITIVE_INFINITY;
        for (int i = 0; i < drawn.size(); i += stride) {
            var cell = drawn.get(i);
            int px = cell.pos.getX(), py = cell.pos.getY(), pz = cell.pos.getZ();
            if (org.joml.Intersectionf.intersectRayAab(
                            origin.x, origin.y, origin.z, ray.x, ray.y, ray.z, px, py, pz, px + 1,
                            py + 1, pz + 1, hit)
                    && hit.x < nearest) {
                nearest = hit.x;
                picked = cell;
            }
        }
        return picked;
    }
}
