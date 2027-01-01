package su.tactics.tsucolonyzone;

import com.minecolonies.api.colony.IColonyManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

final class ServerZones {
    private static final double MAX_EDIT_DISTANCE_SQ = 8 * 8;
    private static final int RESET_COOLDOWN_TICKS = 20;
    private static final Map<ServerPlayer, Session> SESSIONS = new WeakHashMap<>();
    private record PanelAnchor(ResourceLocation dimension, BlockPos pos) {}
    private record PreviewKey(ResourceLocation dimension, long section, long revision) {}
    private static final class Session {
        PanelAnchor open;
        PreviewKey preview;
        int lastEdit = Integer.MIN_VALUE;
        int lastReset = Integer.MIN_VALUE;
    }

    private ServerZones() {}

    static boolean mayEdit(ServerPlayer player, BlockPos pos) {
        if (player instanceof FakePlayer) return false;
        if (player.hasPermissions(2)) return true;
        var colony = IColonyManager.getInstance().getColonyByPosFromWorld(player.serverLevel(), pos);
        return colony != null && player.getUUID().equals(colony.getPermissions().getOwner());
    }
    static void deny(ServerPlayer player) {
        player.displayClientMessage(Component.translatable("message.tsucolonyzone.denied"), true);
    }
    private static ResourceLocation dimension(ServerPlayer p) { return p.level().dimension().location(); }
    private static Session session(ServerPlayer p) { return SESSIONS.computeIfAbsent(p, unused -> new Session()); }
    private static boolean near(ServerPlayer player, BlockPos pos) {
        return player.position().distanceToSqr(Vec3.atCenterOf(pos)) <= MAX_EDIT_DISTANCE_SQ;
    }
    private static Zone accessibleZone(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        if (!near(player, pos) || !level.hasChunkAt(pos) || !(level.getBlockState(pos).getBlock() instanceof MarkerBlock)
            || !mayEdit(player, pos)) return null;
        return ZoneStore.get(level).at(pos);
    }

    static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getPlacedBlock().getBlock() instanceof MarkerBlock
            && (!(event.getEntity() instanceof ServerPlayer player) || !mayEdit(player, event.getPos()))) event.setCanceled(true);
    }
    static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player && event.getState().getBlock() instanceof MarkerBlock
            && !mayEdit(player, event.getPos())) {
            event.setCanceled(true);
            deny(player);
        }
    }
    static void open(ServerPlayer player, BlockPos pos) {
        if (player instanceof FakePlayer) return;
        Zone zone = accessibleZone(player, pos);
        if (zone == null) { deny(player); return; }
        var anchor = new PanelAnchor(dimension(player), pos.immutable());
        session(player).open = anchor;
        sendPanel(player, anchor, ZoneNet.OPEN, zone);
    }
    static void edit(ServerPlayer player, ZoneNet.Edit msg) {
        edit(player, msg.dimension(), msg.anchor(), current ->
            msg.axis() == 6 && msg.delta() == 0 ? current.toggle() : current.change(msg.axis(), msg.delta()));
    }
    static void setOffsets(ServerPlayer player, ZoneNet.SetOffsets msg) {
        edit(player, msg.dimension(), msg.anchor(), current ->
            current.withOffsets(msg.n(), msg.e(), msg.w(), msg.s(), msg.u(), msg.d()));
    }
    static void resetRoutes(ServerPlayer player, ZoneNet.ResetRoutes msg) {
        Session state = openSession(player, msg.dimension(), msg.anchor());
        if (state == null) return;
        ServerLevel level = player.serverLevel();
        int now = level.getServer().getTickCount();
        if (state.lastReset != Integer.MIN_VALUE && now - state.lastReset < RESET_COOLDOWN_TICKS) {
            player.displayClientMessage(Component.translatable("message.tsucolonyzone.reset_cooldown"), true);
            return;
        }
        state.lastReset = now;
        Zone saved = accessibleZone(player, msg.anchor());
        if (saved == null) { close(player, state); return; }
        var colony = IColonyManager.getInstance().getColonyByPosFromWorld(level, saved.anchor());
        if (colony == null) {
            player.displayClientMessage(Component.translatable("message.tsucolonyzone.reset_no_colony"), true);
            return;
        }
        RouteReset.Counts counts = RouteReset.resetLoaded(level, colony, saved);
        player.displayClientMessage(Component.translatable("message.tsucolonyzone.reset_result",
            counts.reset(), counts.checking(), counts.dismount()), false);
    }
    private static Session openSession(ServerPlayer player, ResourceLocation dimension, BlockPos pos) {
        Session state = SESSIONS.get(player);
        return state != null && state.open != null && state.open.dimension.equals(dimension) &&
            state.open.pos.equals(pos) && dimension(player).equals(dimension) ? state : null;
    }
    private static void edit(ServerPlayer player, ResourceLocation dimension, BlockPos pos, UnaryOperator<Zone> apply) {
        Session state = openSession(player, dimension, pos);
        if (state == null) return;
        Zone current = accessibleZone(player, pos);
        if (current == null) { close(player, state); return; }
        int now = player.serverLevel().getServer().getTickCount();
        Zone next = current;
        if (state.lastEdit != now) {
            state.lastEdit = now;
            next = apply.apply(current);
            if (next != current) ZoneStore.get(player.serverLevel()).put(next);
        }
        // Acknowledge even a refused/no-op edit so the client can reconcile its draft.
        sendPanel(player, state.open, ZoneNet.UPDATE, next);
    }
    private static void sendPanel(ServerPlayer player, PanelAnchor anchor, int action, Zone zone) {
        PacketDistributor.sendToPlayer(player, new ZoneNet.Panel(anchor.dimension, anchor.pos, action, zone));
    }
    private static void close(ServerPlayer player, Session state) {
        if (state.open == null) return;
        sendPanel(player, state.open, ZoneNet.CLOSE, null);
        state.open = null;
    }
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player, session(player));
    }
    static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Session state = session(player);
            close(player, state);
            state.preview = null;
            sync(player, state);
        }
    }
    static void onTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer)) {
            Session state = session(player);
            if (state.open != null && (!dimension(player).equals(state.open.dimension) ||
                accessibleZone(player, state.open.pos) == null)) close(player, state);
            sync(player, state);
        }
    }
    private static void sync(ServerPlayer player, Session state) {
        ZoneStore store = ZoneStore.get(player.serverLevel());
        SectionPos section = SectionPos.of(player.blockPosition());
        PreviewKey next = new PreviewKey(dimension(player), section.asLong(), store.revision());
        if (next.equals(state.preview)) return;
        state.preview = next;
        // Include all volumes which can be within render range anywhere in the current section.
        BlockPos origin = section.origin();
        AABB vicinity = new AABB(origin).expandTowards(15, 15, 15).inflate(128.0);
        var batch = new ArrayList<Zone>(ZoneNet.BATCH_MAX);
        boolean reset = true;
        for (Zone z : store.previews()) {
            if (!vicinity.intersects(z.volume())) continue;
            batch.add(z);
            if (batch.size() == ZoneNet.BATCH_MAX) {
                PacketDistributor.sendToPlayer(player, new ZoneNet.Preview(next.dimension, reset, List.copyOf(batch)));
                batch.clear(); reset = false;
            }
        }
        if (reset || !batch.isEmpty()) PacketDistributor.sendToPlayer(player, new ZoneNet.Preview(next.dimension, reset, List.copyOf(batch)));
    }
}
