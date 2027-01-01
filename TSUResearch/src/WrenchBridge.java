package su.tactics.research;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import su.tactics.engineering.api.Portable;
import su.tactics.tsuwrench.api.v1.RegisterPickupAdaptersV1;

/** Loaded only with the optional runtime. No duplicate event handler for the tool. */
final class WrenchBridge {
    static void install(IEventBus bus) {
        bus.addListener((RegisterPickupAdaptersV1 event) -> {
            event.register(ResourceLocation.parse("tsuresearch:desk"),ctx -> Portable.pack(ctx.blockEntity()));
            event.register(ResourceLocation.parse("tsuresearch:laboratory"),ctx -> Portable.pack(ctx.blockEntity()));

        });
    }
}
