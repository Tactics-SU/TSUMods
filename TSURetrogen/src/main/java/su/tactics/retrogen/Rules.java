package su.tactics.retrogen;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.stream.Stream;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.feature.*;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.heightproviders.*;
import net.minecraft.world.level.levelgen.placement.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.Tags;

/** Rules are placed-feature IDs, never arbitrary block IDs or names of ore materials. */
public final class Rules {
    private static final String NC = "nuclearcraft:configurable_ore";

    /** States/counts cover every requested ID in order. Only supported rules have a config
     * fingerprint. before/after are keyed by exactly the proposed positions, not all cells. */
    public record Result(Map<ResourceLocation,String> states, Map<ResourceLocation,String> fingerprints,
                         Map<ResourceLocation,Integer> counts, Map<BlockPos,BlockState> before, Map<BlockPos,BlockState> after) {
        public Result {
            states = frozen(states); fingerprints = frozen(fingerprints); counts = frozen(counts);
            before = frozenPositions(before); after = frozenPositions(after);
        }
        private static <K,V> Map<K,V> frozen(Map<K,V> input) {
            return Collections.unmodifiableMap(new LinkedHashMap<>(input));
        }
        private static Map<BlockPos,BlockState> frozenPositions(Map<BlockPos,BlockState> input) {
            var copy = new LinkedHashMap<BlockPos,BlockState>();
            input.forEach((p,s) -> copy.put(p.immutable(),s)); return Collections.unmodifiableMap(copy);
        }
    }

    private record Plan(String digest, String description, List<Stage> pipeline,int step,int index,BitSet biomes,
                        boolean scattered, RulesOreShape.Ore ore, boolean existing) {}
    private record Entry(ResourceLocation rule, Plan plan, String failure) {}

    public static final class Batch {
        private final RulesChunk chunk;
        private final List<Entry> entries;
        private final Set<ResourceLocation> requested;
        private final Map<ResourceLocation,OreGroups.Group> groups;
        private final Map<String,ResourceLocation> witnesses, unknown;
        private Batch(RulesChunk chunk, List<Entry> entries, List<ResourceLocation> requested, Map<ResourceLocation,OreGroups.Group> groups) {
            this.chunk = chunk; this.entries = List.copyOf(entries); this.requested = Set.copyOf(requested); this.groups = Map.copyOf(groups);
            var found = new HashMap<String,ResourceLocation>(); var unresolved = new HashMap<String,ResourceLocation>();
            for (var e : entries) {
                var g = groups.get(e.rule);
                if (g == null || g.mode() != OreGroups.Mode.skip_group_if_any) continue;
                if (e.plan == null) unresolved.putIfAbsent(g.name(),e.rule);
                else if (e.plan.existing) found.putIfAbsent(g.name(),e.rule);
            }
            witnesses = Map.copyOf(found); unknown = Map.copyOf(unresolved);
        }
        String skipReason(ResourceLocation id) {
            var g = groups.get(id);
            return g==null || g.mode()!=OreGroups.Mode.skip_group_if_any ? "" : " group="+g.name()+" found="+witnesses.get(g.name());
        }

        Map<ResourceLocation,String> descriptions() {
            var out=new LinkedHashMap<ResourceLocation,String>(); for(var e:entries) if(e.plan!=null) out.put(e.rule,e.plan.description);
            return Collections.unmodifiableMap(out);
        }
        boolean equivalent(Batch other) {
            if(!requested.equals(other.requested) || !groups.equals(other.groups) || entries.size()!=other.entries.size() || (chunk==null)!=(other.chunk==null) || chunk!=null && !chunk.equivalent(other.chunk)) return false;
            for(int i=0;i<entries.size();i++) {
                var a=entries.get(i); var b=other.entries.get(i);
                if(!a.rule.equals(b.rule) || !Objects.equals(a.failure,b.failure) || (a.plan==null)!=(b.plan==null)) return false;
                if(a.plan!=null && (!a.plan.digest.equals(b.plan.digest) || !a.plan.biomes.equals(b.plan.biomes) || a.plan.existing!=b.plan.existing)) return false;
            }
            return true;
        }
        /** Pure, repeatable and safe for concurrent calls. Presence is in the original chunk,
         * not a proposal made by an earlier rule. First proposal in caller's rule order wins. */
        public Result compute(boolean forceExisting) {
            return compute(forceExisting,false,null);
        }
        Result computeApi(boolean restore) {
            return compute(false,restore,new ApiLimits.ShapeBudget());
        }
        private Result compute(boolean forceExisting, boolean restore, ApiLimits.ShapeBudget budget) {
            // Restore ignores presence only for the already-applied rules requested by
            // the caller. An unprocessed witness, or an unresolved group member, still vetoes.
            Set<String> otherWitnesses = new HashSet<>();
            if (restore) for (var e : entries) {
                var g = groups.get(e.rule);
                if (!requested.contains(e.rule) && e.plan != null && e.plan.existing
                        && g != null && g.mode() == OreGroups.Mode.skip_group_if_any) otherWitnesses.add(g.name());
            }
            var states = new LinkedHashMap<ResourceLocation,String>();
            var fps = new LinkedHashMap<ResourceLocation,String>();
            var counts = new LinkedHashMap<ResourceLocation,Integer>();
            var before = new LinkedHashMap<BlockPos,BlockState>();
            var after = new LinkedHashMap<BlockPos,BlockState>();
            for (var e : entries) {
                if (!requested.contains(e.rule)) continue; // witness only, never a ledger transition or proposal
                var g = groups.get(e.rule);
                var mode = g==null ? OreGroups.Mode.per_rule : g.mode();
                var p = e.plan; String status; int n = 0;
                if (p == null) status = "unsupported:" + e.failure;
                else {
                    fps.put(e.rule, p.digest);
                    if (!forceExisting && mode==OreGroups.Mode.skip_group_if_any && unknown.containsKey(g.name()))
                        status = "unsupported: unresolved member " + unknown.get(g.name()) + " of group " + g.name();
                    else if (!forceExisting && presenceVeto(mode,restore,p.existing,
                            g!=null && (restore ? otherWitnesses.contains(g.name()) : witnesses.containsKey(g.name())))) status = "skipped_existing";
                    else {
                        var pending = proposals(chunk, p, after, Set.of(), budget);
                        n = pending.size(); status = n == 0 ? "empty" : "ready";
                        pending.forEach((pos,out) -> { before.put(pos, chunk.host(pos)); after.put(pos,out); });
                    }
                }
                states.put(e.rule,status); counts.put(e.rule,n);
            }
            return new Result(states,fps,counts,before,after);
        }
    }

    static boolean presenceVeto(OreGroups.Mode mode,boolean restore,boolean ownPresent,boolean groupWitness) {
        return mode==OreGroups.Mode.per_rule && !restore && ownPresent
                || mode==OreGroups.Mode.skip_group_if_any && groupWitness;
    }

    /** Manual 0.1 API: no existing-output veto; preserve overlay/added precedence and digest. */
    public static String generate(ServerLevel level, ChunkPos chunk, ResourceLocation rule,
                                  Map<BlockPos, BlockState> overlay, Map<BlockPos, BlockState> added,
                                  java.util.function.Consumer<String> describe) throws Exception {
        require(overlay != added, "Overlay and output must not alias");
        var batch = capture(level,chunk,List.of(rule));
        var entry = batch.entries.getFirst();
        if (entry.plan == null) throw new IllegalArgumentException(entry.failure);
        describe.accept(entry.plan.description);
        var occupied = new HashMap<>(overlay); occupied.putAll(added);
        var air = new HashSet<BlockPos>(); occupied.forEach((pos,s) -> { if (s.isAir()) air.add(pos); });
        added.putAll(proposals(batch.chunk,entry.plan,occupied,air,null));
        return entry.plan.digest;
    }

    /** Read one loaded FULL chunk without loading neighbors. Re-capture and compare compute()
     * results with the same flag before applying; load identity, protections and ledger are caller checks. */
    public static Batch capture(ServerLevel level, ChunkPos chunk, List<ResourceLocation> rules) throws Exception {
        return capture(level,chunk,rules,Map.of());
    }
    static Batch capture(ServerLevel level,ChunkPos chunk,List<ResourceLocation> requested,Map<ResourceLocation,OreGroups.Group> groups) throws Exception {
        return capture(level,chunk,requested,groups,HostPalette.legacy());
    }
    static Batch capture(ServerLevel level,ChunkPos chunk,List<ResourceLocation> requested,Map<ResourceLocation,OreGroups.Group> groups,List<Block> hosts) throws Exception {
        require(level.getServer().isSameThread(), "Rules.capture requires server thread");
        var all = new LinkedHashSet<>(requested);
        require(all.size()==requested.size(), "Duplicate placed feature");
        var expanded = new HashSet<String>();
        for (var id : requested) {
            var g = groups.get(id);
            if (g!=null && g.mode()==OreGroups.Mode.skip_group_if_any && expanded.add(g.name())) all.addAll(g.rules());
        }
        var rules = List.copyOf(all);
        require(new HashSet<>(rules).size() == rules.size(), "Duplicate placed feature");
        LevelChunk live = level.getChunkSource().getChunkNow(chunk.x, chunk.z);
        require(live != null && live.getPos().equals(chunk) && live.getFullStatus().isOrAfter(FullChunkStatus.FULL),
                "Chunk is not loaded FULL: " + chunk);
        ChunkGenerator gen = level.getChunkSource().getGenerator();
        boolean supported = gen.getClass() == NoiseBasedChunkGenerator.class || gen.getClass() == FlatLevelSource.class;
        var entries = new ArrayList<Entry>();
        if (!supported) {
            for (var id : rules) entries.add(new Entry(id,null,"Retrogen: Unaudited chunk generator: " + gen.getClass().getName()));
            return new Batch(null,entries,requested,groups);
        }
        var biomeIds = new HashMap<Holder<Biome>,Integer>();
        var actual = Collections.newSetFromMap(new IdentityHashMap<Block,Boolean>());
        require(!level.isDebug() && live.getClass() == LevelChunk.class, "Unsupported debug or custom FULL chunk");
        var copy = new RulesChunk(level.getSeed(),level.getBiomeManager(),live,biomeIds,actual,Set.copyOf(hosts));
        var order = RulesFeatureOrder.capture(gen);
        for (var id : rules) {
            try { entries.add(new Entry(id,compile(level,live,gen,order,biomeIds,actual,id,hosts),null)); }
            catch (IllegalArgumentException ex) { entries.add(new Entry(id,null,ex.getMessage())); }
        }
        return new Batch(copy,entries,requested,groups);
    }

    private static Plan compile(ServerLevel level, LevelChunk live, ChunkGenerator gen, RulesFeatureOrder order,
                                Map<Holder<Biome>,Integer> biomeIds, Set<Block> actual, ResourceLocation rule,List<Block> hosts) throws Exception {
        var regs = level.registryAccess();
        var placed = regs.registryOrThrow(Registries.PLACED_FEATURE).getOptional(rule)
                .orElseThrow(() -> unsupported("Missing placed feature " + rule));
        var configKey = placed.feature().unwrapKey().orElseThrow(() -> unsupported("Inline/unregistered configured feature: " + rule));
        var configured = regs.registryOrThrow(Registries.CONFIGURED_FEATURE).getOptional(configKey)
                .orElseThrow(() -> unsupported("Missing configured feature " + configKey.location()));
        require(configured == placed.feature().value(), "Stale configured feature holder: " + configKey.location());
        var featureId = BuiltInRegistries.FEATURE.getKey(configured.feature());
        boolean nc = featureId != null && NC.equals(featureId.toString());
        boolean scattered = configured.feature() == Feature.SCATTERED_ORE && configured.feature().getClass() == ScatteredOreFeature.class;
        require(nc || scattered || (configured.feature() == Feature.ORE && configured.feature().getClass() == OreFeature.class),
                "Not an audited ore feature: " + rule + " -> " + featureId);
        if (nc) require(ModList.get().getModContainerById("nuclearcraft").map(m -> m.getModInfo().getVersion().toString())
                .orElse("").equals("1.3.6"), "NC configurable ore requires NuclearCraft 1.3.6");
        var ops = regs.createSerializationContext(JsonOps.INSTANCE);
        var pj = PlacedFeature.DIRECT_CODEC.encodeStart(ops, placed).getOrThrow(Rules::unsupported).getAsJsonObject();
        var cj = ConfiguredFeature.DIRECT_CODEC.encodeStart(ops, configured).getOrThrow(Rules::unsupported);
        var mods = placed.placement();
        JsonArray encodedMods = pj.getAsJsonArray("placement");
        require(mods.size() == encodedMods.size() && mods.size() >= 3 && mods.size() <= 4
                && mods.getLast().getClass() == BiomeFilter.class, "Unsupported placement pipeline (require final biome filter): " + rule);
        var fingerprint = new JsonObject();
        fingerprint.addProperty("engine", "bounded-ore/1;1.21.1;21.1.262");
        fingerprint.addProperty("placedId", rule.toString());
        fingerprint.addProperty("configuredId", configKey.location().toString());
        fingerprint.add("placed", pj); fingerprint.add("configured", cj);
        fingerprint.addProperty("dimension", level.dimension().location().toString());
        fingerprint.addProperty("seed", level.getSeed());
        var world = new WorldGenerationContext(gen, live);
        fingerprint.addProperty("minGenY", world.getMinGenY()); fingerprint.addProperty("genDepth", world.getGenDepth());
        fingerprint.addProperty("minBuildY", live.getMinBuildHeight()); fingerprint.addProperty("height", live.getHeight());
        List<Stage> pipeline = new ArrayList<>();
        OreConfiguration ore;
        if (nc) {
            require(mods.size() == 3 && mods.getFirst().getClass() == InSquarePlacement.class
                    && NC.equals(encodedMods.get(1).getAsJsonObject().get("type").getAsString()), "Unexpected NC ore placement: " + rule);
            var settings = RulesNc136.capture(configured, mods.get(1), encodedMods.get(1).getAsJsonObject().get("material").getAsString());
            fingerprint.addProperty("ncVersion", "1.3.6"); fingerprint.addProperty("min", settings.min());
            fingerprint.addProperty("max", settings.max()); fingerprint.addProperty("size", settings.ore().size);
            fingerprint.addProperty("attempts", settings.veins());
            ore = settings.ore();
            pipeline.add(Rules::inSquare);
            // NC spreads ONCE, before sampling all vein heights. Preserve lazy RNG interleaving with vein geometry.
            int lo = settings.min(), hi = Math.max(lo,settings.max()), tries = settings.veins();
            pipeline.add((r,p) -> Stream.generate(() -> p.atY(Mth.randomBetweenInclusive(r,lo,hi))).limit(tries));
        } else {
            require(configured.config() != null && configured.config().getClass() == OreConfiguration.class,
                    "Unexpected ore configuration: " + configKey.location());
            ore = (OreConfiguration) configured.config();
            int i = 0;
            if (mods.size() == 4) {
                var frequency = encodedMods.get(i).getAsJsonObject();
                Class<?> type = mods.get(i++).getClass();
                if (type == CountPlacement.class) {
                    var count = IntProvider.codec(0, 256).parse(ops, frequency.get("count")).getOrThrow(Rules::unsupported);
                    require(count.getClass() == ConstantInt.class || count.getClass() == UniformInt.class,
                            "Unsupported count provider: " + count.getClass().getName());
                    int lo = count.getMinValue(), hi = count.getMaxValue();
                    boolean constant = count.getClass() == ConstantInt.class;
                    pipeline.add((r,p) -> Collections.nCopies(constant ? lo : Mth.randomBetweenInclusive(r,lo,hi), p).stream());
                } else if (type == RarityFilter.class) {
                    int chance = frequency.get("chance").getAsInt();
                    require(chance > 0, "Invalid rarity filter");
                    pipeline.add((r,p) -> r.nextFloat() < 1F / chance ? Stream.of(p) : Stream.empty());
                } else throw unsupported("Unsupported ore frequency modifier: " + type.getName());
            }
            require(mods.get(i++).getClass() == InSquarePlacement.class && mods.get(i).getClass() == HeightRangePlacement.class,
                    "Expected in_square, height_range before biome filter: " + rule);
            var height = encodedMods.get(i).getAsJsonObject().get("height");
            var h = HeightProvider.CODEC.parse(ops,height).getOrThrow(Rules::unsupported);
            pipeline.add(Rules::inSquare);
            if (h.getClass() == ConstantHeight.class) {
                int y = ((ConstantHeight)h).getValue().resolveY(world);
                pipeline.add((r,p) -> Stream.of(p.atY(y)));
            } else {
                require(h.getClass() == UniformHeight.class || h.getClass() == TrapezoidHeight.class,
                        "Unsupported ore height provider: " + h.getClass().getName());
                var json = height.getAsJsonObject();
                int lo = VerticalAnchor.CODEC.parse(ops,json.get("min_inclusive")).getOrThrow(Rules::unsupported).resolveY(world);
                int hi = VerticalAnchor.CODEC.parse(ops,json.get("max_inclusive")).getOrThrow(Rules::unsupported).resolveY(world);
                int plateau = h.getClass() == UniformHeight.class ? Integer.MAX_VALUE : json.has("plateau") ? json.get("plateau").getAsInt() : 0;
                pipeline.add((r,p) -> Stream.of(p.atY(sampleHeight(r,lo,hi,plateau))));
            }
        }
        var detachedOre = validateTargets(ore,fingerprint,hosts);
        boolean existing = ore.targetStates.stream().anyMatch(t -> actual.contains(t.state.getBlock()));
        var placement=order.placement(gen,placed);
        var enabled=placement.biomes();
        var members = new JsonArray();
        enabled.stream().map(b -> b.unwrapKey().orElseThrow(() -> unsupported("Unregistered biome")).location().toString())
                .sorted().forEach(members::add);
        fingerprint.add("biomes",members); fingerprint.addProperty("step",placement.step()); fingerprint.addProperty("index",placement.index());
        var local = new BitSet();
        for (var b : enabled) { var id = biomeIds.get(b); if (id != null) local.set(id); }
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical(fingerprint).toString().getBytes(StandardCharsets.UTF_8)));
        String description = "configured=" + configKey.location() + " placement=" + encodedMods + " size=" + ore.size
                + (nc ? " Y=" + fingerprint.get("min") + ".." + fingerprint.get("max") + " attempts=" + fingerprint.get("attempts") : "")
                + " step="+GenerationStep.Decoration.values()[placement.step()].name().toLowerCase(Locale.ROOT)
                + " activeBiomes=" + enabled.size() + " targets=" + cj.getAsJsonObject().get("config").getAsJsonObject().get("targets");
        return new Plan(digest,description,List.copyOf(pipeline),placement.step(),placement.index(),local,scattered,detachedOre,existing);
    }

    // UniformHeight and TrapezoidHeight 1.21.1, including the empty range and draw order.
    private static int sampleHeight(RandomSource r, int lo, int hi, int plateau) {
        if (lo > hi) return lo;
        int span = hi - lo;
        if (plateau >= span) return Mth.randomBetweenInclusive(r, lo, hi);
        int half = (span - plateau) / 2;
        return lo + Mth.randomBetweenInclusive(r,0,span-half) + Mth.randomBetweenInclusive(r,0,half);
    }

    private static Map<BlockPos,BlockState> proposals(RulesChunk chunk, Plan plan, Map<BlockPos,BlockState> occupied,
                                                       Set<BlockPos> occupiedAir, ApiLimits.ShapeBudget budget) {
        if (plan.biomes.isEmpty()) return Map.of();
        var random = new WorldgenRandom(new XoroshiroRandomSource(0L));
        var origin = new BlockPos(chunk.bounds.getMinBlockX(),chunk.minY,chunk.bounds.getMinBlockZ());
        long decorationSeed = random.setDecorationSeed(chunk.seed, origin.getX(), origin.getZ());
        random.setFeatureSeed(decorationSeed,plan.index,plan.step);
        var biomes = chunk.biomeLookup();
        Map<BlockPos,BlockState> pending = new LinkedHashMap<>();
        var shape = new RulesOreShape(chunk, occupied, occupiedAir, pending, budget);
        Stream<BlockPos> positions = Stream.of(origin);
        for (Stage s : plan.pipeline) positions = positions.flatMap(p -> s.apply(random, p));
        positions.forEach(p -> {
            if (budget != null) budget.spend(1);
            int b = biomes.applyAsInt(p);
            if (b < 0 || !plan.biomes.get(b)) return;
            if (plan.scattered) shape.scattered(p, random, plan.ore); else shape.vein(p, random, plan.ore);
        });
        return pending;
    }

    private interface Stage { Stream<BlockPos> apply(RandomSource r, BlockPos p); }
    private static Stream<BlockPos> inSquare(RandomSource r, BlockPos p) {
        return Stream.of(p.offset(r.nextInt(16), 0, r.nextInt(16)));
    }

    private static RulesOreShape.Ore validateTargets(OreConfiguration ore,JsonObject fp,List<Block> hosts) {
        require(ore.size >= 0 && ore.size <= 64 && ore.discardChanceOnAirExposure >= 0F && ore.discardChanceOnAirExposure <= 1F,
                "Out-of-range ore size or air discard chance");
        require(!ore.targetStates.isEmpty() && ore.targetStates.size() <= 64, "Invalid ore target list size");
        var targets = new JsonArray();
        var resolved = new ArrayList<RulesOreShape.Target>();
        boolean legacy=hosts.equals(HostPalette.legacy()), intersection=false;
        if(!legacy) {
            var ids=new JsonArray(); hosts.forEach(b->ids.add(BuiltInRegistries.BLOCK.getKey(b).toString()));
            fp.add("approvedHostIds",ids);
        }
        for (var t : ore.targetStates) {
            Class<?> test = t.target.getClass();
            require(test == TagMatchTest.class || test == BlockMatchTest.class || test == BlockStateMatchTest.class,
                    "Unsupported ore target predicate: " + test.getName());
            var out = t.state;
            // c:ores is data, not a guarantee of inert onPlace callbacks (e.g. a tagged sponge).
            var blockClass = out.getBlock().getClass();
            require(blockClass == net.minecraft.world.level.block.Block.class || blockClass == net.minecraft.world.level.block.DropExperienceBlock.class,
                    "Unsupported ore block implementation: " + blockClass.getName());
            require(out.is(Tags.Blocks.ORES) && !out.isAir() && !out.hasBlockEntity() && out.getFluidState().isEmpty()
                            && !out.is(Blocks.STONE) && !out.is(Blocks.DEEPSLATE) && !hosts.contains(out.getBlock()),
                    "Output is not a dry, tagged c:ores block: " + out);
            // Encoded tag IDs alone do not detect data-pack changes to their resolved contents.
            // Intersect exact explicitly approved blocks with the real predicate. These tests consume no RNG.
            var matches = new JsonArray();
            var probe = RandomSource.create(0L);
            var accepted = new HashSet<BlockState>();
            for (var block : hosts) {
                for (var state : block.getStateDefinition().getPossibleStates()) {
                    boolean ok = t.target.test(state, probe); matches.add(ok); if (ok) accepted.add(state);
                }
            }
            intersection |= !accepted.isEmpty();
            targets.add(matches); resolved.add(new RulesOreShape.Target(Set.copyOf(accepted), out));
        }
        require(legacy || intersection,"Ore targets do not match any approved host in this dimension");
        fp.add("effectiveHostMatches", targets);
        return new RulesOreShape.Ore(ore.size,ore.discardChanceOnAirExposure,List.copyOf(resolved));
    }

    private static JsonElement canonical(JsonElement e) {
        if (e.isJsonArray()) { var a = new JsonArray(); e.getAsJsonArray().forEach(v -> a.add(canonical(v))); return a; }
        if (!e.isJsonObject()) return e;
        var obj = new JsonObject();
        new TreeSet<>(e.getAsJsonObject().keySet()).forEach(key -> obj.add(key, canonical(e.getAsJsonObject().get(key))));
        return obj;
    }

    static void require(boolean ok, String why) { if (!ok) throw unsupported(why); }
    private static IllegalArgumentException unsupported(String why) { return new IllegalArgumentException("Retrogen: " + why); }
    private Rules() {}
}
