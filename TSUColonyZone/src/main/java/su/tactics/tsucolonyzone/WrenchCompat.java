package su.tactics.tsucolonyzone;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.IModBusEvent;
import su.tactics.tsuwrench.api.v1.RegisterPickupAdaptersV1;

final class WrenchCompat {
    private WrenchCompat() {}

    static void installIfSupported(IEventBus modBus) {
        if (!ModList.get().isLoaded("tsuwrench")) return;

        // Older v1 events exist without plain drops. Resolve the exact instance method
        // used by Bridge, without initializing the optional event or reading a version.
        try {
            Class<?> event = Class.forName("su.tactics.tsuwrench.api.v1.RegisterPickupAdaptersV1",
                    false, WrenchCompat.class.getClassLoader());
            if (!Event.class.isAssignableFrom(event) || !IModBusEvent.class.isAssignableFrom(event)) return;
            MethodHandles.lookup().findVirtual(event, "registerPlainDrop",
                    MethodType.methodType(void.class, ResourceLocation.class, ResourceLocation.class));
        } catch (ReflectiveOperationException | LinkageError incompatibleApi) {
            return;
        }
        Bridge.install(modBus);
    }

    // Only link the typed listener after the probe. Do not mask errors during registration.
    private static final class Bridge {
        static void install(IEventBus modBus) {
            modBus.addListener(RegisterPickupAdaptersV1.class, Bridge::register);
        }

        private static void register(RegisterPickupAdaptersV1 event) {
            var sign = ResourceLocation.fromNamespaceAndPath(TSUColonyZone.ID, "sign");
            event.registerPlainDrop(sign, sign);
            event.registerPlainDrop(ResourceLocation.fromNamespaceAndPath(TSUColonyZone.ID, "wall_sign"), sign);
        }
    }
}
