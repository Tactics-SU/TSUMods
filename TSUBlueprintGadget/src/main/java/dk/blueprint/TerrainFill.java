package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.items.BaseGadget;
import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

final class TerrainFill {
    static final String OP = "terrain";
    private static final Map<UUID, TerrainFill> jobs = new LinkedHashMap<>();
    private final ServerPlayer player;
    private final ServerLevel level;
    private final ItemStack tool;
    private final CopyBounds bounds;
    private final TerrainPlan plan;
    private final UUID request, token = UUID.randomUUID();
    private boolean calculated;
    private final long created;
    private boolean building;
    private int index, placed;

    private TerrainFill(ServerPlayer player, ItemStack tool, UUID request) {
        this.player = player;
        this.level = player.serverLevel();
        this.tool = tool;
        this.request = request;
        bounds = TerrainMode.bounds(tool, player);
        plan = new TerrainPlan(bounds);
        created = level.getGameTime();
    }

    private boolean valid() {
        return player.isAlive() && !player.isRemoved() && player.serverLevel() == level
                && player.mayBuild() && !player.isSpectator() && player.containerMenu == player.inventoryMenu
                && BaseGadget.getGadget(player) == tool && GadgetMode.TERRAIN.matches(tool)
                && bounds.equals(TerrainMode.bounds(tool, player))
                && near(bounds.start()) && near(bounds.end());
    }

    private boolean near(BlockPos pos) {
        return !pos.equals(GadgetNBT.nullPos) && level.isInWorldBounds(pos)
                && level.getWorldBorder().isWithinBounds(pos) && pos.closerToCenterThan(player.position(), 128);
    }

    private String checkArea() {
        if (!bounds.fits() || !near(bounds.start()) || !near(bounds.end())) return "unavailable";
        if (!valid()) return "expired";
        int chunks = 0;
        for (int x = plan.min.getX() >> 4; x <= plan.max.getX() >> 4; x++)
            for (int z = plan.min.getZ() >> 4; z <= plan.max.getZ() >> 4; z++) {
                if (++chunks > 36) return "unavailable";
                if (level.getChunkSource().getChunkNow(x, z) == null) return "unloaded";
            }
        return "";
    }

    static void handle(ServerPlayer player, CompoundTag data) {
        if (data.contains("setStone", net.minecraft.nbt.Tag.TAG_BYTE)) {
            var held = BaseGadget.getGadget(player);
            if (!GadgetMode.TERRAIN.matches(held) || player.containerMenu != player.inventoryMenu
                    || !player.isAlive() || player.isSpectator()) return;
            TerrainMode.setStoneOnly(held, data.getBoolean("setStone"));
            player.containerMenu.broadcastChanges();
            return;
        }
        if (!data.hasUUID(OP)) return;
        var id = data.getUUID(OP);
        var job = jobs.get(player.getUUID());
        if (data.hasUUID("confirm")) {
            if (job != null && job.calculated && !job.building && job.request.equals(id) && job.token.equals(data.getUUID("confirm"))
                    && job.player == player && job.valid() && job.level.getGameTime() - job.created < 1200
                    && data.contains("stone", net.minecraft.nbt.Tag.TAG_BYTE)
                    && data.getBoolean("stone") == TerrainMode.stoneOnly(job.tool)) {
                // Freeze the chosen material before any inventory or ME requests.
                if (TerrainMode.stoneOnly(job.tool)) job.plan.useCobblestone();
                job.building = true;
            } else player.displayClientMessage(Component.translatable("bp.terrain.expired"), true);
            return;
        }
        var tool = BaseGadget.getGadget(player);
        if (!GadgetMode.TERRAIN.matches(tool)) return;
        var next = new TerrainFill(player, tool, id);
        if (next.bounds.start().asLong() != data.getLong("a") || next.bounds.end().asLong() != data.getLong("b")
                || !next.level.dimension().location().toString().equals(data.getString("dimension"))) {
            next.reply("expired");
        } else if (job != null ? job.building || !job.calculated || next.created - job.created < 10
                : jobs.size() >= 8) {
            next.reply("busy");
        } else {
            String error = next.checkArea();
            if (error.isEmpty()) jobs.put(player.getUUID(), next);
            else next.reply(error);
        }
    }

    static void clear() {
        jobs.clear();
    }

    static void tick(ServerTickEvent.Post event) {
        for (var it = jobs.values().iterator(); it.hasNext();) {
            var job = it.next();
            try {
                if (!job.advance()) it.remove();
            } catch (RuntimeException e) {
                it.remove();
                com.mojang.logging.LogUtils.getLogger().error("Terrain fill failed", e);
                if (job.building) job.player.displayClientMessage(Component.translatable("bp.terrain.failed"), true);
                else job.reply("failed");
            }
        }
    }

    private boolean advance() {
        if (!valid()) {
            if (!player.isRemoved() && !calculated) reply("expired");
            return false;
        }
        if (building) {
            if (index % 1024 == 0 && !player.isCreative() && MeSupply.available() && GadgetStorage.autoMe(tool))
                MeSupply.forTerrain(player, tool, new ArrayList<>(plan.cells.subList(index,
                        Math.min(index + 1024, plan.cells.size()))));
            for (int n = 0; n < 32 && index < plan.cells.size(); n++)
                if (place(player, tool, plan.cells.get(index++))) placed++;
            if (index < plan.cells.size()) return true;
            player.displayClientMessage(Component.translatable(placed == index ? "bp.terrain.complete" : "bp.terrain.done",
                    placed, index), false);
            return false;
        }
        if (!calculated) {
            plan.collect(level);
            if (plan.cells.isEmpty()) {
                reply("empty");
                return false;
            }
            calculated = true;
            reply("");
        }
        return level.getGameTime() - created < 1200;
    }
    private void reply(String error) {
        var data = new CompoundTag();
        data.putUUID(OP, request);
        data.putString("error", error);
        if (error.isEmpty()) {
            data.putUUID("confirm", token);
            var cost = new CompoundTag();
            var grid = AreaMask.of(plan.min, plan.max);
            var tops = new int[grid.plane()];
            for (var cell : plan.cells) {
                String id = BuiltInRegistries.BLOCK.getKey(cell.state.getBlock()).toString();
                cost.putInt(id, cost.getInt(id) + 1);
                tops[grid.column(cell.pos, plan.min)] = cell.pos.getY() - plan.min.getY() + 1;
            }
            data.put("cost", cost);
            data.putIntArray("tops", tops);
            data.putLong("energy", player.isCreative() ? 0 : (long) BuildingUtils.getEnergyCost(tool) * plan.cells.size());
        }
        PacketDistributor.sendToPlayer(player, new Blueprint.Response(data));
    }

    static boolean place(ServerPlayer player, ItemStack tool, StatePos cell) {
        var level = player.serverLevel();
        var pos = cell.pos;
        if (!player.mayBuild() || player.isSpectator()
                || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null
                || !level.getBlockState(pos).isAir() || !level.mayInteract(player, pos)
                || !level.isUnobstructed(cell.state, pos, CollisionContext.empty())
                || !TerrainPlan.ground(level.getBlockState(pos.below()))
                || !player.isCreative() && !BuildingUtils.hasEnoughEnergy(tool)) return false;
        if (EventHooks.onBlockPlace(player, BlockSnapshot.create(level.dimension(), level, pos), Direction.UP)
                || !level.getBlockState(pos).isAir()) return false;
        var item = new ItemStack(cell.state.getBlock());
        if (!player.isCreative()) {
            int side = GadgetNBT.getToolValue(tool, GadgetNBT.IntSettings.BIND_DIRECTION.getName());
            if (!BuildingUtils.removeStacksFromInventory(player, List.of(item.copy()), false,
                    GadgetNBT.getBoundPos(tool), side < 0 ? null : Direction.from3DDataValue(side))) return false;
        }
        if (!level.getBlockState(pos).isAir() || !TerrainPlan.ground(level.getBlockState(pos.below()))
                || !level.setBlockAndUpdate(pos, cell.state)) {
            if (!player.isCreative() && !player.addItem(item)) player.drop(item, false);
            return false;
        }
        if (!player.isCreative()) BuildingUtils.useEnergy(tool);
        return true;
    }
}
