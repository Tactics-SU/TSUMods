package su.tactics.tsuunifiedfluids.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import su.tactics.tsuunifiedfluids.config.FluidRef;
import su.tactics.tsuunifiedfluids.config.Rule;
import su.tactics.tsuunifiedfluids.config.RuleSet;
import su.tactics.tsuunifiedfluids.network.AliasSnapshot;

/**
 * Runtime side: decides which registrations to drop and installs registry aliases once the canonical
 * entries exist.
 * <p>
 * NeoForge resolves an alias only when the old id is <em>not</em> registered, so a merged entry must be
 * suppressed and aliased together. Lookups by id ({@code get}, {@code getHolder}, codecs, DeferredHolder
 * binding) then return the canonical object; aliases travel with registry snapshots to clients.
 */
public final class Unifier {
    public static final Logger LOG = LoggerFactory.getLogger("TSUUnifiedFluids");

    static final ResourceLocation FLUID = Registries.FLUID.location();
    static final ResourceLocation BLOCK = Registries.BLOCK.location();
    static final ResourceLocation ITEM = Registries.ITEM.location();
    static final ResourceLocation TYPE = NeoForgeRegistries.Keys.FLUID_TYPES.location();

    private static Unifier instance;

    private enum Kind {
        SOURCE(FLUID), FLOWING(FLUID), BLOCK(Unifier.BLOCK), BUCKET(ITEM), TYPE(Unifier.TYPE);

        final ResourceLocation registry;

        Kind(ResourceLocation registry) {
            this.registry = registry;
        }
    }

    private record Task(Rule rule, Kind kind, ResourceLocation from) {
    }

    private final List<Rule> rules;
    /** registry id -> entry ids whose registration is dropped */
    private final Map<ResourceLocation, Set<ResourceLocation>> suppressed = new HashMap<>();
    private final Map<ResourceLocation, Set<ResourceLocation>> actuallySuppressed = new HashMap<>();
    private final List<Task> pending = new ArrayList<>();
    private final List<Task> absentSiblings = new ArrayList<>();
    private final Set<ResourceLocation> doneRegistries = new HashSet<>();
    private final Set<Object> canonicalObjects = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<Rule, Integer> aliasCount = new HashMap<>();
    private final Map<Task, ResourceLocation> installed = new HashMap<>();
    private AliasSnapshot snapshot;

    public static synchronized Unifier get() {
        if (instance == null) {
            instance = new Unifier(RuleSet.startup(FMLPaths.CONFIGDIR.get(), Unifier::isModLoaded));
        }
        return instance;
    }

    public static boolean isModLoaded(String modId) {
        LoadingModList list = LoadingModList.get();
        if (list == null) throw new IllegalStateException("TSUUnifiedFluids: mod list unavailable during rule activation");
        return list.getModFileById(modId) != null;
    }

    private final Set<ResourceLocation> excludedTags = new HashSet<>();
    /** tag directory ("tags/fluid") -> registry id, for registries with merged entries */
    private final Map<String, ResourceLocation> tagDirectories = new HashMap<>();

    private Unifier(RuleSet ruleSet) {
        this.rules = ruleSet.rules();
        ruleSet.excludedTags().forEach(t -> excludedTags.add(ResourceLocation.parse(t)));
        for (Rule rule : rules) {
            for (FluidRef m : rule.merge()) {
                add(rule, Kind.SOURCE, m.fluid());
                m.flowing().forEach(f -> add(rule, Kind.FLOWING, f));
                add(rule, Kind.BLOCK, m.block());
                add(rule, Kind.BUCKET, m.bucket());
                add(rule, Kind.TYPE, m.type());
            }
            LOG.info("Rule ({}): {} <= {}", rule.source(), rule.canon().fluid(), rule.merge().stream().map(FluidRef::fluid).toList());
        }
        for (ResourceLocation registry : suppressed.keySet()) {
            tagDirectories.put(Registries.tagsDirPath(ResourceKey.createRegistryKey(registry)), registry);
        }
    }

    /** True if a tag file in {@code tagDirectory} named {@code tag} must not contain merged ids. */
    public boolean isExcludedTag(String tagDirectory, ResourceLocation tag) {
        return excludedTags.contains(tag) && tagDirectories.containsKey(tagDirectory);
    }

    /** True if {@code id} is a merged (suppressed, aliased) id of the registry behind {@code tagDirectory}. */
    public boolean isMergedId(String tagDirectory, ResourceLocation id) {
        ResourceLocation registry = tagDirectories.get(tagDirectory);
        return registry != null && suppressed.get(registry).contains(id);
    }

    private void add(Rule rule, Kind kind, String id) {
        if (id == null) {
            return;
        }
        ResourceLocation rl = ResourceLocation.parse(id);
        if (suppressed.computeIfAbsent(kind.registry, k -> new HashSet<>()).add(rl)) {
            pending.add(new Task(rule, kind, rl));
        }
    }

    public boolean hasSuppressions(ResourceLocation registry) {
        return suppressed.containsKey(registry);
    }

    /** Called for every registration attempt; returns true when it must be skipped. */
    public boolean shouldSuppress(ResourceLocation registry, ResourceLocation name) {
        Set<ResourceLocation> set = suppressed.get(registry);
        if (set == null || !set.contains(name)) {
            return false;
        }
        actuallySuppressed.computeIfAbsent(registry, k -> new HashSet<>()).add(name);
        LOG.debug("Suppressed registration of {} in {}", name, registry);
        return true;
    }

    /** True for canonical fluids, fluid types, blocks and buckets (used to settle client extension clashes). */
    public boolean isCanonicalObject(Object o) {
        return canonicalObjects.contains(o);
    }

    /**
     * The id an aliased (merged) id resolves to, for code that compares ids instead of objects.
     * Unknown ids are returned unchanged.
     */
    public static <T> ResourceLocation canonicalId(Registry<T> registry, ResourceLocation id) {
        if (id == null || registry.containsKey(id)) {
            return id;
        }
        return registry.getOptional(id).map(registry::getKey).orElse(id);
    }

    // ---------------------------------------------------------------- aliasing

    /** After all mods handled the RegisterEvent of {@code registry}. */
    public synchronized void afterRegistry(ResourceLocation registry) {
        doneRegistries.add(registry);
        run(false);
    }

    /** After the last RegisterEvent: install what is left, validate, report. */
    public synchronized void finish() {
        if (snapshot != null) {
            return;
        }
        // A late direct registration or suppression must not escape validation just because the
        // sibling appeared absent when its RegisterEvent ended.
        pending.addAll(absentSiblings);
        absentSiblings.clear();
        run(true);
        collectCanonicalObjects();
        List<String> rows = new ArrayList<>(installed.size());
        installed.forEach((task, expected) -> {
            Registry<?> registry = BuiltInRegistries.REGISTRY.get(task.kind.registry);
            ResourceLocation actual = registry.getHolder(task.from).map(h -> h.key().location()).orElse(null);
            if (!expected.equals(actual)) {
                throw incomplete(task, "expected " + expected + ", but lookup resolved to " + actual);
            }
            rows.add(task.kind.registry + " " + task.from + " -> " + actual);
        });
        // Keep the local registration result, not a client's later server-synchronized registry view.
        snapshot = new AliasSnapshot(rows);
        LOG.info("Verified {} registry aliases, SHA-256 {}", snapshot.size(), snapshot.fingerprint());
        for (Rule rule : rules) {
            LOG.info("{} <= {}: {} aliases", rule.canon().fluid(), rule.merge().stream().map(FluidRef::fluid).toList(), aliasCount.getOrDefault(rule, 0));
        }
    }

    public synchronized AliasSnapshot snapshot() {
        if (snapshot == null) {
            throw new IllegalStateException("TSUUnifiedFluids: registry alias verification has not finished");
        }
        return snapshot;
    }

    private static IllegalStateException incomplete(Task t, String reason) {
        return new IllegalStateException("TSUUnifiedFluids: incomplete alias in " + t.kind.registry + " for " + t.from
                + " (canonical fluid " + t.rule.canon().fluid() + ", rule " + t.rule.source() + "): " + reason
                + ". Fix or disable this rule before opening a world.");
    }

    private void run(boolean force) {
        for (Iterator<Task> it = pending.iterator(); it.hasNext(); ) {
            Task t = it.next();
            if (force || (doneRegistries.contains(FLUID) && doneRegistries.contains(t.kind.registry))) {
                if (!apply(t) && !force) absentSiblings.add(t);
                it.remove();
            }
        }
    }

    /** Returns false only for a legitimately absent sibling without a counterpart. */
    private boolean apply(Task t) {
        Registry<?> reg = BuiltInRegistries.REGISTRY.get(t.kind.registry);
        if (reg == null) {
            throw incomplete(t, "registry is missing");
        }
        boolean attempted = actuallySuppressed.getOrDefault(t.kind.registry, Set.of()).contains(t.from);
        if (reg.containsKey(t.from)) {
            // registered through a path we do not intercept: the alias would be ignored by NeoForge
            throw incomplete(t, "old id was registered directly and would shadow its alias");
        }
        ResourceLocation to = target(t);
        if (to != null && !reg.containsKey(to)) {
            throw incomplete(t, "specified " + t.kind + " target " + to + " is not registered");
        }
        if (to == null) {
            if (attempted || t.kind == Kind.SOURCE) {
                throw incomplete(t, "no registered " + t.kind + " counterpart");
            }
            // A guessed sibling the mod never registered can legitimately have no counterpart.
            return false;
        }
        if (!attempted && t.kind != Kind.SOURCE) {
            // the merged mod never tried to register this derived id; aliasing it is harmless but noisy
            LOG.debug("{} {} was never registered by its mod, alias added anyway", t.kind, t.from);
        }
        reg.addAlias(t.from, to);
        installed.put(t, to);
        aliasCount.merge(t.rule, 1, Integer::sum);
        return true;
    }

    private ResourceLocation target(Task t) {
        FluidRef c = t.rule.canon();
        ResourceLocation canonId = ResourceLocation.parse(c.fluid());
        if (!BuiltInRegistries.FLUID.containsKey(canonId)) {
            throw incomplete(t, "canonical source fluid " + canonId + " is not registered");
        }
        Fluid canon = BuiltInRegistries.FLUID.get(canonId);
        return switch (t.kind) {
            case SOURCE -> canonId;
            case FLOWING -> {
                for (String f : c.flowing()) {
                    ResourceLocation rl = ResourceLocation.parse(f);
                    if (BuiltInRegistries.FLUID.containsKey(rl)) {
                        yield rl;
                    }
                }
                if (!c.flowing().isEmpty()) {
                    throw incomplete(t, "none of the specified flowing targets is registered: " + c.flowing());
                }
                yield canon instanceof FlowingFluid ff ? registeredId(BuiltInRegistries.FLUID, ff.getFlowing()) : canonId;
            }
            case BLOCK -> {
                if (c.block() != null) {
                    yield ResourceLocation.parse(c.block());
                }
                Block b = canon.defaultFluidState().createLegacyBlock().getBlock();
                yield b == Blocks.AIR ? null : registeredId(BuiltInRegistries.BLOCK, b);
            }
            case BUCKET -> {
                if (c.bucket() != null) {
                    yield ResourceLocation.parse(c.bucket());
                }
                Item i = canon.getBucket();
                yield i == Items.AIR ? null : registeredId(BuiltInRegistries.ITEM, i);
            }
            case TYPE -> c.type() != null ? ResourceLocation.parse(c.type()) : NeoForgeRegistries.FLUID_TYPES.getKey(canon.getFluidType());
        };
    }

    // Unlike DefaultedMappedRegistry#getKey, this does not mask unregistered objects as air/empty.
    private static <T> ResourceLocation registeredId(Registry<T> registry, T value) {
        return registry.getResourceKey(value).map(ResourceKey::location).orElse(null);
    }

    private void collectCanonicalObjects() {
        for (Rule rule : rules) {
            ResourceLocation id = ResourceLocation.parse(rule.canon().fluid());
            if (!BuiltInRegistries.FLUID.containsKey(id)) {
                continue;
            }
            Fluid f = BuiltInRegistries.FLUID.get(id);
            canonicalObjects.add(f);
            if (f instanceof FlowingFluid ff) {
                canonicalObjects.add(ff.getFlowing());
            }
            canonicalObjects.add(f.getFluidType());
            canonicalObjects.add(f.defaultFluidState().createLegacyBlock().getBlock());
            canonicalObjects.add(f.getBucket());
            canonicalObjects.remove(Blocks.AIR);
            canonicalObjects.remove(Items.AIR);
        }
    }
}
