package su.tactics.tsuunifiedfluids.network;

import io.netty.buffer.ByteBuf;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.network.ConfigurationTask;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import su.tactics.tsuunifiedfluids.TSUUnifiedFluids;
import su.tactics.tsuunifiedfluids.core.Unifier;

/** Required configuration task. The server never completes it on an incompatible snapshot. */
public final class AliasCheck {
    private static final ConfigurationTask.Type TASK = new ConfigurationTask.Type(id("check_aliases"));
    // Values must not retain connections: a peer may disconnect halfway through configuration.
    private static final Map<Connection, Search> searches = Collections.synchronizedMap(new WeakHashMap<>());

    private AliasCheck() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TSUUnifiedFluids.MOD_ID, path);
    }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1"); // Required, configuration-only, main-thread handlers on both sides.
        registrar.configurationToClient(Probe.TYPE, Probe.CODEC, AliasCheck::answer);
        registrar.configurationToServer(Reply.TYPE, Reply.CODEC, AliasCheck::check);
    }

    public static void registerTask(RegisterConfigurationTasksEvent event) {
        event.register(new Task(event.getListener()));
    }

    private record Task(ServerConfigurationPacketListener listener) implements ICustomConfigurationTask {
        public ConfigurationTask.Type type() { return TASK; }

        public void run(Consumer<CustomPacketPayload> sender) {
            if (listener.getConnection().isMemoryConnection()) {
                // Integrated server and local client share the verified singleton.
                Unifier.get().snapshot();
                listener.finishCurrentTask(TASK);
            } else if (!listener.hasChannel(Probe.TYPE) || !listener.hasChannel(Reply.TYPE)) {
                listener.disconnect(Component.literal("TSUUnifiedFluids: this server requires a compatible alias-check protocol."));
            } else {
                Search search = new Search(Unifier.get().snapshot().size());
                searches.put(listener.getConnection(), search);
                sender.accept(new Probe(search.index, false));
            }
        }
    }

    private record Probe(int prefix, boolean detail) implements CustomPacketPayload {
        static final Type<Probe> TYPE = new Type<>(id("alias_probe"));
        static final StreamCodec<ByteBuf, Probe> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Probe::prefix, ByteBufCodecs.BOOL, Probe::detail, Probe::new);
        public Type<Probe> type() { return TYPE; }
    }

    private record Reply(int count, String hash, String detail) implements CustomPacketPayload {
        static final Type<Reply> TYPE = new Type<>(id("alias_reply"));
        static final StreamCodec<ByteBuf, Reply> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Reply::count, ByteBufCodecs.stringUtf8(64), Reply::hash,
                ByteBufCodecs.stringUtf8(AliasSnapshot.MAX_DETAIL), Reply::detail, Reply::new);
        public Type<Reply> type() { return TYPE; }
    }

    private static void answer(Probe probe, IPayloadContext ctx) {
        if (probe.prefix < 0) {
            ctx.disconnect(Component.literal("TSUUnifiedFluids: invalid alias probe."));
            return;
        }
        AliasSnapshot local = Unifier.get().snapshot();
        int index = Math.min(local.size(), probe.prefix);
        ctx.reply(new Reply(local.size(), local.prefixHash(index), probe.detail ? local.describe(index) : ""));
    }

    private static final class Search {
        int peerSize = -1;
        int low, high, index;
        boolean detail;

        Search(int serverSize) { index = serverSize; }
    }

    private static void check(Reply reply, IPayloadContext ctx) {
        Search s = searches.get(ctx.connection());
        if (s == null || reply.count < 0 || reply.hash.length() != 64 || (s.peerSize >= 0 && reply.count != s.peerSize)) {
            searches.remove(ctx.connection());
            ctx.disconnect(Component.literal("TSUUnifiedFluids: invalid or unexpected alias reply."));
            return;
        }
        AliasSnapshot local = Unifier.get().snapshot();
        if (s.peerSize < 0) {
            if (reply.count == local.size() && reply.hash.equals(local.fingerprint())) {
                searches.remove(ctx.connection());
                ctx.finishCurrentTask(TASK);
                return;
            }
            // From here on the decision is final. Only locate a useful difference for the disconnect screen.
            s.peerSize = reply.count;
            s.high = Math.min(local.size(), s.peerSize);
        } else if (s.detail) {
            searches.remove(ctx.connection());
            String client = reply.detail.replaceAll("[^a-z0-9_./: <>\\-]", "?");
            String reason = "TSUUnifiedFluids: registry aliases differ at row " + (s.index + 1L)
                    + ". Server: " + local.describe(s.index) + "; client: " + client
                    + ". Check installed mods and fluid rules, then restart.";
            Unifier.LOG.warn("{}", reason);
            ctx.disconnect(Component.literal(reason));
            return;
        } else if (reply.hash.equals(local.prefixHash(s.index))) {
            s.low = s.index;
        } else {
            s.high = s.index - 1;
        }
        // Locate the longest equal prefix; its length is the first differing row (possibly <end>).
        s.detail = s.low == s.high;
        s.index = s.low + (int) (((long) s.high - s.low + 1) / 2);
        ctx.reply(new Probe(s.index, s.detail));
    }
}
