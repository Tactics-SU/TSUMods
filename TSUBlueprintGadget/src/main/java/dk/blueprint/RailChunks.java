package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import java.util.*;
import java.util.function.Consumer;

/** Server thread only. Hold tickets through the handoff to BG2, never wait on a future. */
public final class RailChunks {
    private static final TicketType<UUID> TICKET = TicketType.create("blueprint_gadget:rail", UUID::compareTo, 1300);
    private static final Map<ServerPlayer, Preparation> waiting = new LinkedHashMap<>();
    private static int budget;
    private final ServerLevel level;
    private final UUID key = UUID.randomUUID();
    private final Set<ChunkPos> held = new HashSet<>();

    RailChunks(ServerLevel level) { this.level = level; }

    boolean ready(Set<ChunkPos> path) {
        var cache = level.getChunkSource();
        boolean ready = true;
        for (var chunk : path) {
            if (cache.getChunkNow(chunk.x, chunk.z) != null) continue;
            ready = false;
            if (!held.contains(chunk)) {
                if (budget <= 0) return false;
                budget--;
                cache.addRegionTicket(TICKET, chunk, 2, key);
                held.add(chunk);
            }
        }
        return ready;
    }

    void release() {
        for (var chunk : held) level.getChunkSource().removeRegionTicket(TICKET, chunk, 2, key);
        held.clear();
    }

    private record Preparation(ItemActionContext context, ItemStack snapshot, BlockPos origin,
                               RailPlan plan, Set<ChunkPos> ends, RailChunks tickets,
                               int started, Consumer<ItemActionContext> resume) {}

    public static boolean defer(ItemActionContext ctx, Consumer<ItemActionContext> resume) {
        var tool = ctx.stack();
        if (!(ctx.player() instanceof ServerPlayer player) || !Blueprint.supportsPaste(tool)
                || !GadgetNBT.getMode(tool).getId().getPath().equals("paste")) return false;
        var data = BG2Data.get(player.server.overworld());
        if (!(data.getCopyPasteList(GadgetNBT.getUUID(tool), false) instanceof RailPlan plan)) return false;
        if (RailPlan.blocked(plan)) {
            player.displayClientMessage(Component.translatable("bp.railVersion"), false);
            return true;
        }
        if (waiting.containsKey(player)) return true;
        var hit = BaseGadget.getHitPos(ctx);
        var origin = AxisLocks.origin(tool, hit);
        var ends = new LinkedHashSet<ChunkPos>();
        for (var arc : plan.arcs) {
            for (var end : List.of(arc.a(), arc.b())) {
                var pos = origin.offset(end.pos());
                if (!ctx.level().isInWorldBounds(pos) || !ctx.level().getWorldBorder().isWithinBounds(pos)) {
                    player.displayClientMessage(Component.translatable("bp.railBounds"), false);
                    return true;
                }
                ends.add(new ChunkPos(pos));
            }
        }
        var cache = player.serverLevel().getChunkSource();
        if (ends.stream().allMatch(c -> cache.getChunkNow(c.x, c.z) != null)) return false;
        var saved = new ItemActionContext(hit, ctx.hitResult(), player, ctx.level(), ctx.hand(), tool);
        var snapshot = tool.copy();
        GadgetNBT.clearAnchorPos(snapshot);
        waiting.put(player, new Preparation(saved, snapshot, origin, plan, ends,
                new RailChunks(player.serverLevel()), player.server.getTickCount(), resume));
        player.displayClientMessage(Component.translatable("bp.railLoading"), true);
        return true;
    }

    static boolean cancel(ServerPlayer player, ItemStack tool) {
        var prep = waiting.get(player);
        if (prep == null || prep.context.stack() != tool) return false;
        waiting.remove(player);
        prep.tickets.release();
        return true;
    }

    private static Preparation resuming;

    static RailChunks claim(ServerPlayer owner, ItemStack tool, BlockPos origin) {
        var current = resuming;
        if (current == null || current.context.player() != owner || current.context.stack() != tool
                || !current.origin.equals(origin)) return new RailChunks(owner.serverLevel());
        resuming = null;
        return current.tickets;
    }

    static void tick() {
        budget = 2;
        for (var player : List.copyOf(waiting.keySet())) {
            var p = waiting.get(player);
            if (p == null) continue;
            var ctx = p.context;
            var tool = ctx.stack();
            var snapshot = tool.copy();
            GadgetNBT.clearAnchorPos(snapshot);
            boolean valid = !player.isRemoved() && !player.isSpectator() && player.level() == ctx.level()
                    && player.getItemInHand(ctx.hand()) == tool && ItemStack.matches(snapshot, p.snapshot)
                    && AxisLocks.origin(tool, BaseGadget.getHitPos(ctx)).equals(p.origin)
                    && BG2Data.get(player.server.overworld()).getCopyPasteList(GadgetNBT.getUUID(tool), false) == p.plan;
            boolean expired = player.server.getTickCount() - p.started >= 1200;
            if (valid && !expired && !p.tickets.ready(p.ends)) continue;
            waiting.remove(player);
            try {
                if (valid && !expired) {
                    resuming = p;
                    p.resume.accept(ctx);
                } else if (!player.isRemoved()) player.displayClientMessage(Component.translatable(
                        expired ? "bp.railTimeout" : "bp.railCancelled"), false);
            } finally {
                if (!valid || expired || resuming != null) p.tickets.release();
                resuming = null;
            }
        }
    }

    static void clear() {
        waiting.values().forEach(p -> p.tickets.release());
        waiting.clear();
    }
}
