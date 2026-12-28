package dk.blueprint;

import com.direwolf20.buildinggadgets2.client.renderer.MyRenderMethods;
import com.direwolf20.buildinggadgets2.client.renderer.OurRenderTypes;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.awt.Color;

final class BoundsPreview {
    static void terrain(PoseStack pose, net.minecraft.core.BlockPos min, int width, int[] tops) {
        var source = Minecraft.getInstance().renderBuffers().bufferSource();
        var type = OurRenderTypes.lines();
        var lines = source.getBuffer(type);
        pose.pushPose();
        pose.translate(min.getX(), min.getY() + .01, min.getZ());
        for (int i = 0; i < tops.length; i++) {
            if (tops[i] == 0) continue;
            var a = new Vec3(i % width, tops[i], i / width);
            var b = a.add(1, 0, 1);
            int color = 0xcc53e8d4;
            line(pose, lines, a, a.add(1, 0, 0), color);
            line(pose, lines, a, a.add(0, 0, 1), color);
            if (i % width == width - 1 || tops[i+1] != tops[i]) line(pose, lines, b, b.add(0, 0, -1), color);
            if (i + width >= tops.length || tops[i+width] != tops[i]) line(pose, lines, b, b.add(-1, 0, 0), color);
        }
        source.endBatch(type);
        pose.popPose();
    }

    static void draw(PoseStack pose, CopyBounds bounds, Direction face, int step) {
        MyRenderMethods.renderCopy(pose, bounds.start(), bounds.end(), Color.GREEN);
        if (face == null) return;
        var source = Minecraft.getInstance().renderBuffers().bufferSource();
        var type = OurRenderTypes.lines();
        var lines = source.getBuffer(type);
        var normal = Vec3.atLowerCornerOf(face.getNormal());
        var horizontal = face.getAxis().isVertical() ? Direction.EAST : face.getClockWise();
        var vertical = face.getAxis().isVertical() ? Direction.SOUTH : Direction.UP;
        var u = Vec3.atLowerCornerOf(horizontal.getNormal()).scale(bounds.size(horizontal.getAxis()) * .5);
        var v = Vec3.atLowerCornerOf(vertical.getNormal()).scale(bounds.size(vertical.getAxis()) * .5);
        var center = bounds.start().getCenter().lerp(bounds.end().getCenter(), .5)
                .add(normal.scale(bounds.size(face.getAxis()) * .5));
        pose.pushPose();
        pose.translate(center.x, center.y, center.z);
        int color = step == 0 ? 0xffff6060 : step > 0 ? 0xff52ffff : 0xffffbc45;
        for (int sign : new int[]{-1, 1}) {
            var a = u.scale(sign);
            var b = v.scale(sign);
            line(pose, lines, a.add(v), a.subtract(v), color);
            line(pose, lines, b.add(u), b.subtract(u), color);
            line(pose, lines, a.add(v), a.scale(-1).subtract(v), color);
        }
        if (step != 0) {
            var tip = normal.scale(step);
            line(pose, lines, Vec3.ZERO, tip, color);
            for (var side : new Vec3[]{u.normalize(), v.normalize()}) {
                for (int sign : new int[]{-1, 1})
                    line(pose, lines, tip, tip.scale(.65).add(side.scale(sign * .22)), color);
            }
        }
        source.endBatch(type);
        pose.popPose();
    }

    private static void line(PoseStack pose, VertexConsumer out, Vec3 a, Vec3 b, int color) {
        var n = b.subtract(a).normalize().toVector3f();
        for (var p : new Vec3[]{a, b})
            out.addVertex(pose.last(), (float)p.x, (float)p.y, (float)p.z)
                    .setColor(color).setNormal(pose.last(), n.x, n.y, n.z);
    }
}
