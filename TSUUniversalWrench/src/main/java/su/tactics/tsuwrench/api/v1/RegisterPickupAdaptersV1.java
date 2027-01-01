package su.tactics.tsuwrench.api.v1;

import java.util.function.BiConsumer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.event.IModBusEvent;

/** Subscribe on your mod bus on BOTH physical sides. Registrations are only accepted during dispatch. */
public final class RegisterPickupAdaptersV1 extends Event implements IModBusEvent {
    private final BiConsumer<ResourceLocation, PickupAdapterV1> sink;
    private final BiConsumer<ResourceLocation, ResourceLocation> plainDropSink;

    /** Original v1 dispatcher constructor (retained for binary compatibility). Do not construct or repost this event. */
    public RegisterPickupAdaptersV1(BiConsumer<ResourceLocation, PickupAdapterV1> sink) {
        this(sink, (block, item) -> { throw new IllegalStateException("No plain-drop dispatcher"); });
    }

    /** Internal dispatcher constructor. Mod authors subscribe to the event. */
    public RegisterPickupAdaptersV1(BiConsumer<ResourceLocation, PickupAdapterV1> sink,
                                    BiConsumer<ResourceLocation, ResourceLocation> plainDropSink) {
        this.sink = sink;
        this.plainDropSink = plainDropSink;
    }

    /** Exact registered block ID in your mod ID's namespace. A duplicate disables pickup for that ID. */
    public void register(ResourceLocation blockId, PickupAdapterV1 adapter) { sink.accept(blockId, adapter); }

    /**
     * Opt in one exact non-BE block to the deterministic, clean default drop of its own registered placement item.
     * IDs must belong to this mod; standing and wall blocks may name the same item. Orientation is not retained.
     * Requires Wrench 0.5.1-plain-drop-local or compatible; use a mod dependency range before linking this method.
     */
    public void registerPlainDrop(ResourceLocation blockId, ResourceLocation itemId) { plainDropSink.accept(blockId, itemId); }
}
