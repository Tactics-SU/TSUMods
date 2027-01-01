package su.tactics.drones;

import java.util.*;
import dev.ftb.mods.ftbteams.api.FTBTeamsAPI;
import dev.ftb.mods.ftbteams.api.Team;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import su.tactics.drones.api.DroneOrders.*;

public final class Orders extends SavedData {
    static final int LIMIT = 4096;
    enum Phase { ACTIVE, PAUSED, COMPLETE, CANCELLED }
    static final class Job {
        final int id;
        final UUID owner, team, confirmation;
        final ResourceKey<Level> dimension;
        final List<Cell> cells;
        final BitSet done = new BitSet();
        Phase phase = Phase.ACTIVE;

        Job(int id, UUID owner, UUID team, UUID confirmation, ResourceKey<Level> dimension, List<Cell> cells) {
            this.id=id; this.owner=owner; this.team=team; this.confirmation=confirmation;
            this.dimension=dimension; this.cells=List.copyOf(cells);
        }
        boolean open() { return phase==Phase.ACTIVE || phase==Phase.PAUSED; }
        String status() { return "#"+id+" "+phase+" "+done.cardinality()+"/"+cells.size(); }
    }
    final Map<Integer, Job> jobs = new LinkedHashMap<>();
    private int next = 1;

    static Orders get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
            new Factory<>(Orders::new, Orders::load, null), "tsudrones_orders");
    }
    static UUID team(ServerPlayer p) {
        var api = FTBTeamsAPI.api();
        return api.isManagerLoaded() ? api.getManager().getTeamForPlayerID(p.getUUID())
            .map(Team::getId).orElse(null) : null;
    }
    public static Result submit(ServerPlayer p, UUID confirmation, List<Cell> cells) {
        ServerLevel level = p.serverLevel();
        if (!level.getServer().isSameThread()) throw new IllegalStateException("server thread required");
        UUID team = team(p);
        if (team==null || confirmation==null) return new Rejected("Нет команды или подтверждения");
        Orders data = get(level);
        int open = 0;
        for (Job j : data.jobs.values()) {
            if (j.owner.equals(p.getUUID()) && j.confirmation.equals(confirmation))
                return j.team.equals(team) && j.dimension==level.dimension() && j.cells.equals(cells)
                    ? new Accepted(j.id) : new Rejected("Конфликт подтверждения");
            if (j.team.equals(team) && j.open()) open++;
        }
        if (open>=16 || cells.isEmpty() || cells.size()>LIMIT)
            return new Rejected("Лимит: 16 открытых заказов команды, 1–4096 блоков");
        Set<BlockPos> targets = new HashSet<>();
        for (Cell c : cells) {
            if (!targets.add(c.pos()) || !level.isInWorldBounds(c.pos()) || !level.getWorldBorder().isWithinBounds(c.pos()))
                return new Rejected("Повтор или координаты вне мира: "+c.pos().toShortString());
            if (!Building.supported(c.state())) return new Rejected("Не поддерживается: "+c.state());
        }
        Job j = new Job(data.next++,p.getUUID(),team,confirmation,level.dimension(),cells);
        data.jobs.put(j.id,j);
        data.setDirty();
        return new Accepted(j.id);
    }

    void mark(Job j, int index, boolean done) {
        if (j.done.get(index)==done) return;
        j.done.set(index,done);
        if (j.done.cardinality()==j.cells.size()) j.phase=Phase.COMPLETE;
        setDirty();
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider provider) {
        root.putInt("version",1);
        root.putInt("next",next);
        ListTag list = new ListTag();
        for (Job j : jobs.values()) {
            CompoundTag tag = new CompoundTag();
            tag.putInt("id",j.id);
            tag.putUUID("owner",j.owner);
            tag.putUUID("team",j.team);
            tag.putUUID("confirmation",j.confirmation);
            tag.putString("level",j.dimension.location().toString());
            tag.putString("phase",j.phase.name());
            tag.putLongArray("done",j.done.toLongArray());
            ListTag cells = new ListTag();
            for (Cell c : j.cells) {
                CompoundTag block = NbtUtils.writeBlockState(c.state());
                block.putLong("pos",c.pos().asLong());
                cells.add(block);
            }
            tag.put("cells",cells);
            list.add(tag);
        }
        root.put("jobs",list);
        return root;
    }

    static Orders load(CompoundTag root, HolderLookup.Provider provider) {
        if (root.getInt("version")!=1) throw new IllegalArgumentException("Unknown TSUDrones order format");
        Orders data = new Orders();
        data.next=root.getInt("next");
        var blocks = provider.lookupOrThrow(Registries.BLOCK);
        for (Tag entry : root.getList("jobs",Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag)entry;
            List<Cell> cells = new ArrayList<>();
            for (Tag cell : t.getList("cells",Tag.TAG_COMPOUND)) {
                CompoundTag block = (CompoundTag)cell;
                cells.add(new Cell(BlockPos.of(block.getLong("pos")),NbtUtils.readBlockState(blocks,block)));
            }
            Job j = new Job(t.getInt("id"),t.getUUID("owner"),t.getUUID("team"),t.getUUID("confirmation"),
                ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(t.getString("level"))),cells);
            j.phase=Phase.valueOf(t.getString("phase"));
            j.done.or(BitSet.valueOf(t.getLongArray("done")));
            data.jobs.put(j.id,j);
        }
        return data;
    }
}
