package su.tactics.tsuwrench;

import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.network.ConfigurationTask;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Refuse mismatched API registries before either side can route a wrench click differently. Tags use the normal registry tag sync. */
final class ExternalParity {
    private record Check(String fingerprint) implements CustomPacketPayload {
        static final Type<Check> ID = new Type<>(ResourceLocation.fromNamespaceAndPath(TsuWrench.ID, "pickup_v1_registry"));
        @Override public Type<Check> type() { return ID; }
    }

    private static final ConfigurationTask.Type TASK = new ConfigurationTask.Type(Check.ID.id());

    static void packets(RegisterPayloadHandlersEvent event) {
        event.registrar("pickup-v1").configurationBidirectional(Check.ID, ByteBufCodecs.stringUtf8(64)
                .map(Check::new, Check::fingerprint), (packet, context) -> {
            var local = ExternalAdapters.fingerprint();
            if (!local.equals(packet.fingerprint())) {
                context.disconnect(Component.literal("TSU Wrench API v1 registry differs; install matching Wrench integrations on both sides."));
            } else if (context.flow() == PacketFlow.CLIENTBOUND) {
                context.reply(new Check(local));
            } else {
                try {
                    context.finishCurrentTask(TASK);
                } catch (IllegalStateException unexpected) {
                    context.disconnect(Component.literal("Unexpected TSU Wrench API v1 registry reply."));
                }
            }
        });
    }

    static void tasks(RegisterConfigurationTasksEvent event) {
        event.register(new ICustomConfigurationTask() {
            @Override public void run(Consumer<CustomPacketPayload> sender) { sender.accept(new Check(ExternalAdapters.fingerprint())); }
            @Override public ConfigurationTask.Type type() { return TASK; }
        });
    }
}
