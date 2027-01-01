package su.tactics.colonyloading;

import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.core.colony.Colony;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.HandlerThread;

public final class Network {
    private final Loading service;
    private final Map<ServerPlayer,Integer> lastEdit = new WeakHashMap<>();
    private final Map<ServerPlayer,Integer> lastPoll = new WeakHashMap<>();
    public static volatile Snapshot latest;
    Network(Loading service) { this.service = service; }

    public record Request(long window, ResourceLocation dimension, int colony, BlockPos hall,
                          long revision, String action) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("tsucolonyloading","request"));
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((b,p) -> {
            b.writeLong(p.window); b.writeResourceLocation(p.dimension); b.writeVarInt(p.colony);
            b.writeBlockPos(p.hall); b.writeLong(p.revision); b.writeUtf(p.action,16);
        }, b -> new Request(b.readLong(),b.readResourceLocation(),b.readVarInt(),b.readBlockPos(),b.readLong(),b.readUtf(16)));
        public Type<Request> type() { return TYPE; }
    }

    public record Snapshot(long window, long revision, boolean enabled, boolean editable, String minimum,
                           List<String> choices, String status, String reason, int territory, int requested,
                           int covered, int ready, int online, int local, int global, int level) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("tsucolonyloading","snapshot"));
        static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.of((b,p) -> {
            b.writeLong(p.window); b.writeLong(p.revision); b.writeBoolean(p.enabled); b.writeBoolean(p.editable);
            b.writeUtf(p.minimum,16); b.writeUtf(String.join(",",p.choices),32); b.writeUtf(p.status,16); b.writeUtf(p.reason,64);
            b.writeVarInt(p.territory); b.writeVarInt(p.requested); b.writeVarInt(p.covered); b.writeVarInt(p.ready);
            b.writeVarInt(p.online); b.writeVarInt(p.local); b.writeVarInt(p.global); b.writeVarInt(p.level);
        }, b -> new Snapshot(b.readLong(),b.readLong(),b.readBoolean(),b.readBoolean(),b.readUtf(16),
            decodeChoices(b.readUtf(32)),b.readUtf(16),b.readUtf(64),b.readVarInt(),b.readVarInt(),b.readVarInt(),
            b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readVarInt(),b.readVarInt()));
        public Type<Snapshot> type() { return TYPE; }
        private static List<String> decodeChoices(String s) { return s.isEmpty() ? List.of() : List.of(s.split(",")); }
    }

    void register(RegisterPayloadHandlersEvent event) {
        var r = event.registrar("1").executesOn(HandlerThread.MAIN);
        r.playToServer(Request.TYPE,Request.CODEC,(p,ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) handle(player,p);
        });
        r.playToClient(Snapshot.TYPE,Snapshot.CODEC,(p,ctx) -> latest = p);
    }

    private void handle(ServerPlayer player, Request p) {
        var world = player.serverLevel();
        boolean edit = !p.action.equals("query");
        var limits = edit ? lastEdit : lastPoll;
        int tick = world.getServer().getTickCount();
        Integer last = limits.get(player);
        if (last != null && tick - last < (edit ? 3 : 5)) return;
        limits.put(player,tick);
        if (!world.dimension().location().equals(p.dimension) || p.colony <= 0 || !p.hall.closerToCenterThan(player.position(),8)
            || !world.hasChunkAt(p.hall) || player.isSpectator() || !player.isAlive()) return;
        var col = IColonyManager.getInstance().getColonyByDimension(p.colony,world.dimension());
        if (!(col instanceof Colony c) || c.getWorld()!=world) return;
        var hall = c.getServerBuildingManager().getTownHall();
        var l = service.lease(c);
        if (hall == null || !hall.getPosition().equals(p.hall) || l == null) return;
        boolean admin = player.hasPermissions(2);
        boolean owner = player.getUUID().equals(c.getPermissions().getOwner());
        if (!owner && !admin && !c.getPermissions().getPlayers().containsKey(player.getUUID())) return;
        boolean editable = (owner || admin) && (Loading.options(c).isEmpty() || Loading.options(c).getInt("schemaVersion")==1);
        var choices = editable && (admin || Settings.OWNER_RANK.get())
            ? Settings.RANKS.stream().filter(Settings.ALLOWED.get()::contains).toList() : List.<String>of();
        if (edit) {
            if (!editable || p.revision != l.revision) return;
            String rank = Loading.rank(c);
            boolean on = Loading.enabled(c);
            if (p.action.equals("off")) on = false;
            else if (p.action.equals("on")) {
                if (!Settings.ENABLED.get() || !Settings.ALLOWED.get().contains(rank) || hall.getBuildingLevel()<Settings.LEVEL.get()) return;
                on = true;
            } else if (choices.contains(p.action)) rank = p.action;
            else return;
            service.configure(c,on,rank);
        }
        String reason = l.reason.replace(' ','_');
        PacketDistributor.sendToPlayer(player,new Snapshot(p.window,l.revision,Loading.enabled(c),editable,Loading.rank(c),choices,
            l.status.name().toLowerCase(Locale.ROOT),reason,l.territory.size(),l.admitted ? l.territory.size() : 0,
            l.covered,l.ready,l.online,Settings.LOCAL.get(),Settings.GLOBAL.get(),Settings.LEVEL.get()));
    }
}
