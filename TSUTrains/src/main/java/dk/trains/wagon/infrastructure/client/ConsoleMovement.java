package dk.trains.wagon.infrastructure.client;

import com.simibubi.create.content.contraptions.actors.trainControls.ControlsMovementBehaviour;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;

import net.minecraft.client.renderer.MultiBufferSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

public final class ConsoleMovement extends ControlsMovementBehaviour {
    @Override
    public void tick(MovementContext ctx) {
        if (ctx.world.isClientSide) {
            ConsoleRenderer.update(ctx);
        }
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void renderInContraption(
            MovementContext ctx,
            VirtualRenderWorld world,
            ContraptionMatrices matrices,
            MultiBufferSource buffers) {
        ConsoleRenderer.draw(ctx, world, matrices, buffers);
    }
}
