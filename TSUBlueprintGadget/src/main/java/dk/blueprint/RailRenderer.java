package dk.blueprint;

import com.direwolf20.buildinggadgets2.client.renderer.MyRenderMethods.MultiplyAlphaRenderTypeBuffer;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.VectorHelper;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.trains.track.TrackRenderer;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

/** Рендер Create использует локальную систему координат первого конца. */
public final class RailRenderer {
    private static java.util.UUID cachedId;
    private static RailPreview cached;

    public static void ghost(RenderLevelStageEvent event, Player player, ItemStack stack, RailPlan plan) {
        var id = GadgetNBT.getCopyUUID(stack);
        if (!id.equals(cachedId)) {
            cachedId = id;
            cached = new RailPreview(plan);
            cached.update(plan, plan, (state, count) -> {});
        }
        var anchor = OffsetScreen.anchor(GadgetNBT.getAnchorPos(stack));
        var hit = anchor.equals(GadgetNBT.nullPos)
                ? VectorHelper.getLookingAt(player, stack).getBlockPos() : anchor;
        var origin = OffsetScreen.origin(stack, hit.above().offset(GadgetNBT.getRelativePaste(stack)));
        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        var mc = Minecraft.getInstance();
        pose.pushPose();
        pose.translate(origin.getX() - camera.x, origin.getY() - camera.y, origin.getZ() - camera.z);
        draw(cached, mc.level, pose,
                new MultiplyAlphaRenderTypeBuffer(mc.renderBuffers().bufferSource(), .5f));
        pose.popPose();
    }

    static void draw(RailPreview rails, ClientLevel level, PoseStack pose, MultiBufferSource buffers) {
        if (rails.visible.isEmpty()) return;
        var vertices = buffers.getBuffer(RenderType.cutoutMipped());
        for (var curve : rails.visible) {
            var start = curve.bePositions.getFirst();
            pose.pushPose();
            pose.translate(start.getX(), start.getY(), start.getZ());
            TrackRenderer.renderBezierTurn(level, curve, pose, vertices);
            pose.popPose();
        }
    }
}
