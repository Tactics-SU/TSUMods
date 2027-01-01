package su.tactics.tsucolonyzone;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

public final class ZoneNet {
    static final int BATCH_MAX = 512;
    static final int CLOSE = 0, OPEN = 1, UPDATE = 2;
    private static volatile Consumer<Panel> showPanel = p -> {};
    private static volatile Consumer<Preview> showPreview = p -> {};

    private ZoneNet() {}

    public static void onClient(Consumer<Panel> panel, Consumer<Preview> preview) {
        showPanel = panel;
        showPreview = preview;
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("3").executesOn(HandlerThread.MAIN);
        registrar.playToServer(Edit.TYPE, Edit.CODEC, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) ServerZones.edit(player, msg);
        });
        registrar.playToServer(SetOffsets.TYPE, SetOffsets.CODEC, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) ServerZones.setOffsets(player, msg);
        });
        registrar.playToServer(ResetRoutes.TYPE, ResetRoutes.CODEC, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) ServerZones.resetRoutes(player, msg);
        });
        registrar.playToClient(Panel.TYPE, Panel.CODEC, (msg, ctx) -> showPanel.accept(msg));
        registrar.playToClient(Preview.TYPE, Preview.CODEC, (msg, ctx) -> showPreview.accept(msg));
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String key) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(TSUColonyZone.ID, key));
    }

    public record Edit(ResourceLocation dimension, BlockPos anchor, int axis, int delta) implements CustomPacketPayload {
        public static final Type<Edit> TYPE = id("edit");
        static final StreamCodec<RegistryFriendlyByteBuf, Edit> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeResourceLocation(p.dimension); buf.writeBlockPos(p.anchor);
            buf.writeByte(p.axis); buf.writeByte(p.delta);
        }, buf -> new Edit(buf.readResourceLocation(), buf.readBlockPos(), buf.readByte(), buf.readByte()));
        @Override public Type<Edit> type() { return TYPE; }
    }

    public record SetOffsets(ResourceLocation dimension, BlockPos anchor, int n, int e, int w, int s, int u, int d)
            implements CustomPacketPayload {
        static final Type<SetOffsets> TYPE = id("set_offsets");
        static final StreamCodec<RegistryFriendlyByteBuf, SetOffsets> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeResourceLocation(p.dimension); buf.writeBlockPos(p.anchor);
            buf.writeByte(p.n); buf.writeByte(p.e); buf.writeByte(p.w);
            buf.writeByte(p.s); buf.writeByte(p.u); buf.writeByte(p.d);
        }, buf -> new SetOffsets(buf.readResourceLocation(), buf.readBlockPos(), buf.readByte(), buf.readByte(),
            buf.readByte(), buf.readByte(), buf.readByte(), buf.readByte()));
        @Override public Type<SetOffsets> type() { return TYPE; }
    }

    public record ResetRoutes(ResourceLocation dimension, BlockPos anchor) implements CustomPacketPayload {
        static final Type<ResetRoutes> TYPE = id("reset_routes");
        static final StreamCodec<RegistryFriendlyByteBuf, ResetRoutes> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeResourceLocation(p.dimension); buf.writeBlockPos(p.anchor);
        }, buf -> new ResetRoutes(buf.readResourceLocation(), buf.readBlockPos()));
        @Override public Type<ResetRoutes> type() { return TYPE; }
    }

    public record Panel(ResourceLocation dimension, BlockPos anchor, int action, Zone zone) implements CustomPacketPayload {
        static final Type<Panel> TYPE = id("panel");
        static final StreamCodec<RegistryFriendlyByteBuf, Panel> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeResourceLocation(p.dimension); buf.writeBlockPos(p.anchor); buf.writeByte(p.action);
            if (p.zone != null) writeOffsets(buf, p.zone);
        }, buf -> {
            var dimension = buf.readResourceLocation();
            var anchor = buf.readBlockPos();
            int action = buf.readUnsignedByte();
            if (action > UPDATE) throw new IllegalArgumentException("Invalid zone panel action");
            return new Panel(dimension, anchor, action, action == CLOSE ? null : readOffsets(buf, anchor));
        });
        @Override public Type<Panel> type() { return TYPE; }
        public boolean opens() { return action == OPEN; }
        public boolean closes() { return action == CLOSE; }
    }

    public record Preview(ResourceLocation dimension, boolean reset, List<Zone> zones) implements CustomPacketPayload {
        static final Type<Preview> TYPE = id("preview");
        static final StreamCodec<RegistryFriendlyByteBuf, Preview> CODEC = StreamCodec.of((buf, p) -> {
            buf.writeResourceLocation(p.dimension); buf.writeBoolean(p.reset); buf.writeVarInt(p.zones.size());
            for (Zone z : p.zones) { buf.writeBlockPos(z.anchor()); writeOffsets(buf, z); }
        }, buf -> {
            var dimension = buf.readResourceLocation();
            boolean reset = buf.readBoolean();
            int n = buf.readVarInt();
            if (n < 0 || n > BATCH_MAX) throw new IllegalArgumentException("Invalid zone preview batch size");
            var zones = new ArrayList<Zone>(n);
            for (int i = 0; i < n; i++) zones.add(readOffsets(buf, buf.readBlockPos()));
            return new Preview(dimension, reset, List.copyOf(zones));
        });
        @Override public Type<Preview> type() { return TYPE; }
    }

    private static void writeOffsets(RegistryFriendlyByteBuf buf, Zone z) {
        buf.writeByte(z.n()); buf.writeByte(z.e()); buf.writeByte(z.w());
        buf.writeByte(z.s()); buf.writeByte(z.u()); buf.writeByte(z.d()); buf.writeBoolean(z.preview());
    }
    private static Zone readOffsets(RegistryFriendlyByteBuf buf, BlockPos anchor) {
        return new Zone(anchor, buf.readByte(), buf.readByte(), buf.readByte(),
            buf.readByte(), buf.readByte(), buf.readByte(), buf.readBoolean());
    }
}
