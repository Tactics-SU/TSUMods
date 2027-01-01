package su.tactics.engineering;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import su.tactics.engineering.api.Portable;
import su.tactics.tsuwrench.api.v1.RegisterPickupAdaptersV1;

/** Loaded only with the optional runtime. No duplicate event handler for the tool. */
final class WrenchBridge {
    static void install(IEventBus bus) {
        bus.addListener((RegisterPickupAdaptersV1 event) -> {
            event.register(ResourceLocation.parse("tsuengineering:item_port"),ctx -> Portable.pack(ctx.blockEntity()));
            event.register(ResourceLocation.parse("tsuengineering:electric_drive"),ctx -> Portable.pack(ctx.blockEntity()));
            event.register(ResourceLocation.parse("tsuengineering:energy_input"),ctx -> Portable.pack(ctx.blockEntity()));
            for(String id:java.util.List.of("data_port","cable_clip","junction"))
                event.register(ResourceLocation.parse("tsuengineering:"+id),
                    ctx -> new net.minecraft.world.item.ItemStack(ctx.state().getBlock()));
            event.register(ResourceLocation.parse("tsuengineering:shaft_drive"),
                ctx -> new net.minecraft.world.item.ItemStack(ctx.state().getBlock()));
        });
    }
}
