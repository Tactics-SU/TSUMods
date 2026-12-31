package dk.trains.wagon.infrastructure.client;

import com.mojang.math.Axis;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;

import dev.engine_room.flywheel.lib.model.baked.PartialModel;

import dk.trains.wagon.infrastructure.CabConsole;

import net.createmod.catnip.render.CachedBuffers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

public final class ConsoleRenderer {
    private static final PartialModel NEEDLE = part("needle"),
            POWER = part("traction"),
            BRAKE = part("brake");
    private static final float SLOPE = (float) Math.atan(.375);

    private static PartialModel part(String name) {
        return PartialModel.of(ResourceLocation.fromNamespaceAndPath("tsutrains", "block/" + name));
    }

    public static void init() {} // Register partial models before the first resource bake.

    private static final class Instruments {
        float speed, power, brake, previousSpeed, previousPower, previousBrake;
    }

    private static Instruments readings(MovementContext ctx) {
        if (!(ctx.temporaryData instanceof Instruments)) {
            ctx.temporaryData = new Instruments();
        }
        return (Instruments) ctx.temporaryData;
    }

    static void update(MovementContext ctx) {
        var d = readings(ctx);
        d.previousSpeed = d.speed;
        d.previousPower = d.power;
        d.previousBrake = d.brake;
        // Motion is in blocks/tick. Smooth the signal before estimating acceleration.
        float measured = (float) ctx.motion.length();
        if (measured > 4) {
            return;
        }
        d.speed += .32f * (measured - d.speed);
        float change = d.speed - d.previousSpeed;
        float power = Mth.clamp(d.speed * .8f + 32 * change, 0, 1);
        float brake = Mth.clamp(-48 * change - .025f, 0, 1);
        d.power += .22f * (power - d.power);
        d.brake += .24f * (brake - d.brake);
    }

    static void draw(
            MovementContext ctx,
            VirtualRenderWorld world,
            ContraptionMatrices matrices,
            MultiBufferSource buffers) {
        var d = readings(ctx);
        float t = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        var pose = matrices.getModel();
        pose.pushPose();
        pose.translate(.5, 0, .5);
        pose.mulPose(
                Axis.YP.rotationDegrees(
                        -90 * ctx.state.getValue(CabConsole.FACING).get2DDataValue()));
        pose.translate(-.5, 0, -.5);
        pose.pushPose();
        double cy = (12.5 - .375 * 5.25 + .30) / 16;
        pose.translate(.5, cy, 5.25 / 16);
        pose.mulPose(Axis.XP.rotation(SLOPE));
        pose.mulPose(
                Axis.YP.rotation(
                        (float) (-20 * Math.PI / 13)
                                * Mth.clamp(Mth.lerp(t, d.previousSpeed, d.speed), 0, 1)));
        pose.mulPose(Axis.XP.rotation(-SLOPE));
        pose.translate(-.5, -cy, -5.25 / 16);
        render(NEEDLE, ctx, world, matrices, buffers);
        pose.popPose();
        float dz = -6.7f * Mth.lerp(t, d.previousPower, d.power) / 16;
        pose.translate(0, -.375 * dz, dz);
        render(POWER, ctx, world, matrices, buffers);
        dz = 6.7f * Mth.lerp(t, d.previousBrake, d.brake) / 16 - dz;
        pose.translate(0, -.375 * dz, dz);
        render(BRAKE, ctx, world, matrices, buffers);
        pose.popPose();
    }

    private static void render(
            PartialModel part,
            MovementContext ctx,
            VirtualRenderWorld world,
            ContraptionMatrices matrices,
            MultiBufferSource buffers) {
        CachedBuffers.partial(part, ctx.state)
                .transform(matrices.getModel())
                .light(LevelRenderer.getLightColor(world, ctx.localPos))
                .useLevelLight(ctx.world, matrices.getWorld())
                .renderInto(matrices.getViewProjection(), buffers.getBuffer(RenderType.solid()));
    }
}
