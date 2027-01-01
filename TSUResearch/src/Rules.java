package su.tactics.research;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.*;

final class Rules extends SimplePreparableReloadListener<Rules.Index> {
    record Option(ResourceLocation id,List<ResourceLocation> requires,int preparation,
                  Map<Item,Integer> packs,String signature) {
        boolean open(Progress state,UUID team) {
            for(var dep:requires) if(!state.has(team,dep)) return false;
            return true;
        }
    }
    record Cost(int cycles,int experiment,int processing,List<Option> options) {
        Cost(int cycles,int ticks,Map<Item,Integer> packs) {
            this(cycles,ticks,0,List.of(new Option(DEFAULT,List.of(),0,packs,"")));
        }
        boolean staged() { return processing>0; }
        int work(int stage,Option option) {
            return switch(stage) {
                case 1 -> option.preparation;
                case 3 -> processing;
                default -> experiment;
            };
        }
    }
    static final ResourceLocation DEFAULT = ResourceLocation.parse("tsuresearch:general");
    static final ResourceLocation MECHANICS = ResourceLocation.parse("tsuresearch:mechanics");
    static final ResourceLocation METALLURGY=ResourceLocation.parse("tsuresearch:metallurgy");
    static final ResourceLocation ELECTRICS=ResourceLocation.parse("tsuresearch:electrics");
    static final List<ResourceLocation> FIELDS=List.of(MECHANICS,METALLURGY,ELECTRICS);
    static boolean supported(ResourceLocation field,Map<ResourceLocation,Integer> limits) {
        return (FIELDS.contains(field) || DEFAULT.equals(field))
            && limits.entrySet().stream().allMatch(e->RC1.getOrDefault(e.getKey(),0)>=e.getValue());
    }
    record Part(ResourceLocation id, ResourceLocation field, boolean manual,
                Map<ResourceLocation,Integer> limits, Cost cost) {
        boolean accepts(ResourceLocation field, Map<ResourceLocation,Integer> available) {
            if (field == null) return manual;
            // The first mechanical controller also handles legacy single-cost technologies.
            return (this.field.equals(field) || (MECHANICS.equals(field) && DEFAULT.equals(this.field))) && limits.entrySet().stream()
                .allMatch(e -> available.getOrDefault(e.getKey(),0) >= e.getValue());
        }
    }
    static final ResourceLocation LAB_LEVEL=su.tactics.research.api.ResearchAccess.LAB_LEVEL;
    static final Map<ResourceLocation,Integer> RC1=Map.of(LAB_LEVEL,1);
    record Tech(List<ResourceLocation> requires, List<Part> parts, int labLevel) {
        Tech(List<ResourceLocation> requires,List<Part> parts) { this(requires,parts,0); }
        boolean allows(Map<ResourceLocation,Integer> capabilities) {
            return labLevel==0 || capabilities.getOrDefault(LAB_LEVEL,0)>=labLevel;
        }
        Tech(List<ResourceLocation> requires, Cost cost, int level) {
            this(requires, cost == null ? List.of() : List.of(new Part(DEFAULT,DEFAULT,false,Map.of(),cost)),level);
        }
        boolean accessible(java.util.function.Predicate<ResourceLocation> known) {
            return requires.stream().allMatch(known) && parts.stream().allMatch(p->
                p.cost.options.stream().anyMatch(o->o.requires.stream().allMatch(known)));
        }
        int total() { return parts.stream().mapToInt(p -> p.cost.cycles).sum(); }
    }

    static Tech technology(JsonObject json, List<ResourceLocation> requires) {
        int level=json.has("lab_level") ? positive(json.get("lab_level")) : 0;
        if (!json.has("parts")) return new Tech(requires,json.has("cost") ? cost(json.getAsJsonObject("cost")) : null,level);
        if (json.has("cost")) throw new IllegalArgumentException("Use parts OR cost");
        var parts = new LinkedHashMap<ResourceLocation,Part>();
        long total = 0;
        for (var el : json.getAsJsonArray("parts")) {
            var obj = el.getAsJsonObject();
            if (!Set.of("id","field","manual","limits","cost").containsAll(obj.keySet()))
                throw new IllegalArgumentException("Unknown part field");
            var id = ResourceLocation.parse(obj.get("id").getAsString());
            var field = ResourceLocation.parse(obj.get("field").getAsString());
            if (obj.has("manual") && !obj.getAsJsonPrimitive("manual").isBoolean())
                throw new IllegalArgumentException("manual must be a boolean");
            boolean manual = obj.has("manual") && obj.get("manual").getAsBoolean();
            var limits = new HashMap<ResourceLocation,Integer>();
            if (obj.has("limits")) obj.getAsJsonObject("limits").entrySet().forEach(e -> {
                if (limits.put(ResourceLocation.parse(e.getKey()),positive(e.getValue())) != null)
                    throw new IllegalArgumentException("Duplicate limit");
            });
            if (manual && !limits.isEmpty()) throw new IllegalArgumentException("Hand work cannot supply machine conditions");
            var price = cost(obj.getAsJsonObject("cost"));
            total += price.cycles;
            if (parts.put(id,new Part(id,field,manual,Map.copyOf(limits),price)) != null)
                throw new IllegalArgumentException("Duplicate part "+id);
        }
        if (total < 1 || total > Integer.MAX_VALUE) throw new IllegalArgumentException("Invalid total cycles");
        return new Tech(requires,List.copyOf(parts.values()),level);
    }
    record Index(Map<ResourceLocation,Tech> techs, Map<ResourceLocation,ResourceLocation> recipes) {}
    private static volatile Index index = new Index(Map.of(), Map.of());
    static Index snapshot() { return index; }
    static void clear() { index = new Index(Map.of(), Map.of()); }
    static Tech get(ResourceLocation id) { return index.techs.get(id); }
    static ResourceLocation required(ResourceLocation recipe) { return index.recipes.get(recipe); }
    static Set<ResourceLocation> technologies() { return index.techs.keySet(); }

    private static int positive(JsonElement e) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()
                || !e.getAsString().matches("[1-9][0-9]*"))
            throw new IllegalArgumentException("Expected positive integer: "+e);
        return Integer.parseInt(e.getAsString());
    }

    private static List<ResourceLocation> ids(JsonObject json, String field) {
        var ids = new LinkedHashSet<ResourceLocation>();
        if (json.has(field)) for (var entry : json.getAsJsonArray(field)) {
            if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()
                    || !ids.add(ResourceLocation.parse(entry.getAsString())))
                throw new IllegalArgumentException("Bad or duplicate "+field+": "+entry);
        }
        return List.copyOf(ids);
    }

    private static Cost cost(JsonObject obj) {
        return cost(obj,id->{
            Item item=BuiltInRegistries.ITEM.get(id);
            return item==Items.AIR ? null : item;
        });
    }

    static Cost cost(JsonObject obj,java.util.function.Function<ResourceLocation,Item> lookup) {
        int cycles=positive(obj.get("cycles"));
        if(!obj.has("stages")) {
            var unit=obj.has("work")?"work":"ticks_per_cycle";
            if(!obj.keySet().equals(Set.of("cycles",unit,"packs")))
                throw new IllegalArgumentException("Expected cycles, work, packs");
            return new Cost(cycles,positive(obj.get(unit)),packs(obj,lookup,null));
        }
        var stages=obj.getAsJsonObject("stages");
        if(!obj.keySet().equals(Set.of("cycles","stages","options"))
                || !stages.keySet().equals(Set.of("experiment","processing")))
            throw new IllegalArgumentException("Expected stages {experiment, processing} and options");
        int experiment=positive(stages.get("experiment")), processing=positive(stages.get("processing"));
        var options=new LinkedHashMap<ResourceLocation,Option>();
        for(var element:obj.getAsJsonArray("options")) {
            var row=element.getAsJsonObject();
            if(!Set.of("id","requires","preparation","packs").containsAll(row.keySet())
                    || !row.getAsJsonPrimitive("id").isString()) throw new IllegalArgumentException("Bad option");
            var id=ResourceLocation.parse(row.get("id").getAsString());
            var requires=ids(row,"requires");
            int prep=positive(row.get("preparation"));
            var price=new TreeMap<ResourceLocation,Integer>();
            var items=packs(row,lookup,price);
            String key=prep+"/"+experiment+"/"+processing+new TreeSet<>(requires)+price.toString();
            var signature=UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            if(options.put(id,new Option(id,requires,prep,items,signature))!=null)
                throw new IllegalArgumentException("Duplicate option "+id);
        }
        if(options.isEmpty()) throw new IllegalArgumentException("No options");
        return new Cost(cycles,experiment,processing,List.copyOf(options.values()));
    }

    private static Map<Item,Integer> packs(JsonObject obj,java.util.function.Function<ResourceLocation,Item> lookup,
                                           Map<ResourceLocation,Integer> price) {
        Map<Item,Integer> packs = new HashMap<>();
        obj.getAsJsonObject("packs").entrySet().forEach(entry -> {
            var id = ResourceLocation.parse(entry.getKey());
            var item = lookup.apply(id);
            int count = positive(entry.getValue());
            if (item == null || packs.put(item,count) != null)
                throw new IllegalArgumentException("Unknown or duplicate pack "+id);
            if(price!=null) price.put(id,count);
        });
        long slots = packs.entrySet().stream().mapToLong(e ->
            Math.ceilDiv(e.getValue(), e.getKey().getDefaultInstance().getMaxStackSize())).sum();
        if (slots < 1 || slots > 9) throw new IllegalArgumentException("One cycle must fit 1–9 slots");
        return Map.copyOf(packs);
    }

    static void validate(Map<ResourceLocation,Tech> techs) {
        techs.forEach((id,t)-> {
            for(var p:t.parts) for(var o:p.cost.options) for(var dep:o.requires)
                if(dep.equals(id) || !techs.containsKey(dep))
                    throw new IllegalArgumentException("Invalid prerequisite "+dep+" for "+id+"/"+o.id);
        });
        var done = new LinkedHashSet<ResourceLocation>();
        while (done.size() < techs.size()) {
            int before = done.size();
            techs.forEach((id,t) -> {
                if (t.accessible(done::contains)) done.add(id);
            });
            if (done.size() == before) {
                var invalid = new HashSet<>(techs.keySet());
                invalid.removeAll(done);
                throw new IllegalArgumentException("Missing prerequisite or cycle: "+invalid);
            }
        }
        // A fallback may make the graph valid while a particular alternative is unreachable.
        // Only re-evaluate if our known topological order did not already witness it.
        var prior=new HashSet<ResourceLocation>();
        for(var id:done) {
            Set<ResourceLocation> without=null;
            for(var p:techs.get(id).parts) for(var o:p.cost.options) {
                if(prior.containsAll(o.requires)) continue;
                if(without==null) without=withoutTarget(techs,prior,id);
                if(!without.containsAll(o.requires))
                    System.getLogger("tsuresearch").log(System.Logger.Level.WARNING,
                        "Unreachable research option "+id+" / "+p.id+" / "+o.id);
            }
            prior.add(id);
        }
    }

    private static Set<ResourceLocation> withoutTarget(Map<ResourceLocation,Tech> techs,
                                                        Set<ResourceLocation> prior,ResourceLocation target) {
        var known=new HashSet<>(prior);
        int before;
        do {
            before=known.size();
            techs.forEach((id,t)->{
                if(!id.equals(target) && !known.contains(id) && t.accessible(known::contains)) known.add(id);
            });
        } while(before<known.size());
        return known;
    }

    @Override protected Index prepare(ResourceManager manager, ProfilerFiller profiler) {
        var files = FileToIdConverter.json("tsuresearch/technologies");
        Map<ResourceLocation,Tech> techs = new HashMap<>();
        Map<ResourceLocation,ResourceLocation> recipes = new HashMap<>();
        files.listMatchingResources(manager).forEach((path, resource) -> {
            var id = files.fileToId(path);
            try (var reader = resource.openAsReader()) {
                var json = JsonParser.parseReader(reader).getAsJsonObject();
                if (!Set.of("requires","recipes","cost","parts","lab_level").containsAll(json.keySet()))
                    throw new IllegalArgumentException("Unknown field: "+json.keySet());
                var requires = ids(json,"requires");
                var gates = ids(json,"recipes");
                var tech = technology(json,requires);
                if (tech.parts.isEmpty() && (gates.isEmpty() || json.has("requires")))
                    throw new IllegalArgumentException("Missing cost");
                techs.put(id,tech);
                for (var recipe : gates) {
                    var previous = recipes.putIfAbsent(recipe,id);
                    if (previous != null) throw new IllegalArgumentException(recipe+" already in "+previous);
                }
            } catch (IOException | RuntimeException e) {
                throw new IllegalArgumentException("Invalid technology "+path,e);
            }
        });
        validate(techs);
        return new Index(Map.copyOf(techs),Map.copyOf(recipes));
    }

    @Override protected void apply(Index next, ResourceManager manager, ProfilerFiller profiler) {
        index = next;
    }
}
