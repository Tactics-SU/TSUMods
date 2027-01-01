package me.cortex.voxy.client.core;

import me.cortex.voxy.client.core.rendering.Viewport;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;

// ABI of the stock Roxy remap, not an implementation. Never included in the addon's JAR.
public abstract class VoxyRenderSystem {
    public abstract Viewport<?> setupViewport(ChunkRenderMatrices matrices, double x, double y, double z);
    public abstract void renderOpaque(Viewport<?> viewport);
}
