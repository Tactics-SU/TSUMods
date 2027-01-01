package su.tactics.research;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

final class Progress extends SavedData {
    final Links links=new Links(this);
    private static final Factory<Progress> FACTORY = new Factory<>(Progress::new, Progress::load);
    private final Map<UUID,Set<ResourceLocation>> unlocks = new HashMap<>();
    private final Map<UUID,List<ResourceLocation>> queues = new HashMap<>();
    private final Map<UUID,Map<ResourceLocation,Map<ResourceLocation,Integer>>> paid = new HashMap<>();

    static Progress get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "tsuresearch");
    }

    boolean has(UUID owner, ResourceLocation tech) {
        return owner != null && unlocks.getOrDefault(owner, Set.of()).contains(tech);
    }

    List<ResourceLocation> queue(UUID owner) {
        return List.copyOf(queues.getOrDefault(owner,List.of()));
    }

    int completed(UUID owner, ResourceLocation id) {
        var tech = Rules.get(id);
        if (tech == null) return 0;
        int n = 0;
        for (var part : tech.parts()) n += completed(owner,id,part);
        return n;
    }

    int completed(UUID owner, ResourceLocation id, Rules.Part part) {
        return Math.min(part.cost().cycles(), paid.getOrDefault(owner,Map.of()).getOrDefault(id,Map.of())
            .getOrDefault(part.id(),0));
    }

    boolean grant(UUID owner, ResourceLocation id) {
        if (!unlocks.computeIfAbsent(owner,k -> new HashSet<>()).add(id)) return false;
        if (queues.containsKey(owner)) queues.get(owner).remove(id);
        if (paid.containsKey(owner)) paid.get(owner).remove(id);
        setDirty();
        return true;
    }

    boolean enqueue(UUID owner, ResourceLocation id) {
        var t = Rules.get(id);
        if (t == null || t.parts().isEmpty() || has(owner,id)) return false;
        var q = queues.computeIfAbsent(owner,k -> new ArrayList<>());
        if (q.contains(id) || !t.accessible(dep -> has(owner,dep) || q.contains(dep))) return false;
        q.add(id);
        setDirty();
        return true;
    }

    boolean remove(UUID owner, ResourceLocation id) {
        var q = queues.get(owner);
        if (q == null || !q.contains(id)) return false;
        var prior=new HashSet<ResourceLocation>();
        for (var other : q) {
            var t=Rules.get(other);
            if(t!=null && prior.contains(id) && t.accessible(dep->has(owner,dep)||prior.contains(dep))
                    && !t.accessible(dep->has(owner,dep)||(!id.equals(dep)&&prior.contains(dep)))) return false;
            prior.add(other);
        }
        q.remove(id);
        setDirty();
        return true;
    }

    ResourceLocation active(UUID owner) {
        var q = queues.get(owner);
        while (q != null && !q.isEmpty()) {
            var id = q.getFirst();
            var t = Rules.get(id);
            if (t == null || t.parts().isEmpty() || !t.requires().stream().allMatch(dep -> has(owner,dep))) return null;
            if (completed(owner,id) < t.total()) return id;
            grant(owner,id); // price reduced by a reload
        }
        return null;
    }

    // Only called synchronously after a successful withdrawal for the current head.
    void advance(UUID owner, ResourceLocation id, Rules.Part part) {
        paid.computeIfAbsent(owner,k -> new HashMap<>()).computeIfAbsent(id,k -> new HashMap<>())
            .merge(part.id(),1,Integer::sum);
        if (completed(owner,id) >= Rules.get(id).total()) grant(owner,id);
        setDirty();
    }

    private static Progress load(CompoundTag root, HolderLookup.Provider access) {
        var state = new Progress();
        state.links.load(root);
        var teams = root.getCompound("teams");
        for (String id : teams.getAllKeys()) {
            var values = new HashSet<ResourceLocation>();
            for (Tag t : teams.getList(id, Tag.TAG_STRING)) values.add(ResourceLocation.parse(t.getAsString()));
            state.unlocks.put(UUID.fromString(id), values);
        }
        var work = root.getCompound("research");
        for (var key : work.getAllKeys()) {
            var owner = UUID.fromString(key);
            var data = work.getCompound(key);
            var q = new ArrayList<ResourceLocation>();
            for (var entry : data.getList("queue",Tag.TAG_STRING)) {
                var id = ResourceLocation.parse(entry.getAsString());
                if (!state.has(owner,id) && !q.contains(id)) q.add(id);
            }
            state.queues.put(owner,q);
            var counts = new HashMap<ResourceLocation,Map<ResourceLocation,Integer>>();
            var saved = data.getCompound("paid");
            for (var id : saved.getAllKeys()) {
                var parts = new HashMap<ResourceLocation,Integer>();
                if (saved.contains(id,Tag.TAG_INT)) parts.put(Rules.DEFAULT,saved.getInt(id));
                else {
                    var amounts = saved.getCompound(id);
                    for (var part : amounts.getAllKeys()) parts.put(ResourceLocation.parse(part),amounts.getInt(part));
                }
                counts.put(ResourceLocation.parse(id),parts);
            }
            state.paid.put(owner,counts);
        }
        return state;
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider access) {
        var teams = new CompoundTag();
        unlocks.forEach((id, techs) -> {
            var list = new ListTag();
            techs.stream().sorted().forEach(t -> list.add(StringTag.valueOf(t.toString())));
            teams.put(id.toString(), list);
        });
        root.put("teams",teams);
        links.save(root);
        var work = new CompoundTag();
        queues.forEach((owner,q) -> {
            var data = new CompoundTag();
            var list = new ListTag();
            q.forEach(id -> list.add(StringTag.valueOf(id.toString())));
            var counts = new CompoundTag();
            paid.getOrDefault(owner,Map.of()).forEach((id,parts) -> {
                if (parts.size()==1 && parts.containsKey(Rules.DEFAULT))
                    counts.putInt(id.toString(),parts.get(Rules.DEFAULT));
                else {
                    var tag = new CompoundTag();
                    parts.forEach((key,n) -> tag.putInt(key.toString(),n));
                    counts.put(id.toString(),tag);
                }
            });
            data.put("queue",list);
            data.put("paid",counts);
            work.put(owner.toString(),data);
        });
        root.put("research",work);
        return root;
    }
}
