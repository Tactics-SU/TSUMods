package su.tactics.tsubiters.api;

import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;

/** Posted on NeoForge.EVENT_BUS once per server start. Use your own namespace and a fresh instance per group. */
public final class RegisterMarchAlgorithms extends Event {
    private final BiConsumer<ResourceLocation,Supplier<MarchAlgorithm>> registry;

    public RegisterMarchAlgorithms(BiConsumer<ResourceLocation,Supplier<MarchAlgorithm>> registry) {
        this.registry = registry;
    }

    public void register(ResourceLocation id, Supplier<MarchAlgorithm> factory) {
        registry.accept(Objects.requireNonNull(id), Objects.requireNonNull(factory));
    }
}
