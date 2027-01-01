package su.tactics.tsuwrench;

import com.mojang.logging.LogUtils;
import cpw.mods.modlauncher.Launcher;
import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.ITransformerActivity;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Cached only for method evidence on the linked classes; never caches live loot data. */
final class LootGuardEvidence {
    private static final String RESOURCE = "/tsuwrench-loot-guards-053.tsv";
    private record Probe(String module, String owner, String name, String descriptor, Set<Integer> cuts, String digest) { }
    private static final Map<String, List<Probe>> PROFILES = load();
    private static final ClassValue<Map<String, Boolean>> VERIFIED = new ClassValue<>() {
        @Override protected Map<String, Boolean> computeValue(Class<?> ignored) { return new HashMap<>(); }
    };

    static boolean matches(Class<?> anchor, String profile) {
        var cache = VERIFIED.get(anchor);
        synchronized (cache) {
            return cache.computeIfAbsent(profile, key -> verify(anchor, key));
        }
    }

    private static boolean verify(Class<?> anchor, String profile) {
        var probes = PROFILES.get(profile);
        if (probes == null || probes.isEmpty()) return false;
        for (var probe : probes) {
            try {
                var owner = probe.owner.replace('.', '/');
                try (var source = codeResource(anchor, probe, owner)) {
                    var method = LootGuardCode.method(Objects.requireNonNull(source), owner, probe.name, probe.descriptor);
                    if (probe.digest.equals(LootGuardCode.fingerprint(method, probe.cuts))) continue;
                }
            } catch (IOException | ReflectiveOperationException | RuntimeException | LinkageError unproved) {
                // Fall through: same fail-closed result as changed instructions.
            }
            LogUtils.getLogger().debug("Loot guard {} not confirmed: {}#{}{}", profile, probe.owner, probe.name, probe.descriptor);
            return false;
        }
        return true;
    }

    private static java.io.InputStream codeResource(Class<?> anchor, Probe probe, String owner)
            throws ReflectiveOperationException, IOException {
        if (probe.module.startsWith("mixin:")) {
            // Mixin source classes may not be loadable. Read the original delegate from its module,
            // not a resource selected by an arbitrary same-named entry on the class path.
            return anchor.getModule().getLayer().findModule(probe.module.substring(6)).orElseThrow()
                    .getResourceAsStream(owner + ".class");
        }
        var type = Class.forName(probe.owner, false, anchor.getClassLoader());
        if (probe.module.equals("self") ? type != anchor : !probe.module.equals(type.getModule().getName())) return null;
        if (!knownTransformations(type)) return null;
        return type.getResourceAsStream("/" + owner + ".class");
    }

    private static boolean knownTransformations(Class<?> type) {
        // A class resource is pre-transform. Do not equate it with the linked method if the
        // platform recorded an unknown transformer. Access changes / side stripping do not
        // rewrite the instructions of methods that remain present for this side.
        IEnvironment env = Launcher.INSTANCE.environment();
        var trail = env.getProperty(IEnvironment.Keys.AUDITTRAIL.get()).orElseThrow();
        var activities = trail.getActivityFor(type.getName());
        var name = type.getName();
        if (!name.equals(CACHED_OBJECT) && !name.equals(AFFIX_HELPER)) return knownTransformations(name, activities);
        // ModLauncher sometimes reports just the phase. In that case recover the actual
        // merged owners from the linked methods, not Mixin's transient ClassInfo cache.
        boolean verified = knownTransformations(name, activities);
        if (!verified) {
            var applied = Arrays.stream(type.getDeclaredMethods()).map(m -> m.getAnnotation(MixinMerged.class))
                    .filter(Objects::nonNull).map(MixinMerged::mixin).collect(Collectors.toUnmodifiableSet());
            if (applied.isEmpty() || !knownTransformations(name, activities, applied)) return false;
        }
        // Even when APP is missing, verify the wrapper and its delegate for a transformed cache.
        return !name.equals(CACHED_OBJECT) || activities.stream().noneMatch(a -> a.getType() == ITransformerActivity.Type.PLUGIN
                && "mixin".equals(a.getContext()[0])) || verify(type, "placebo-hash");
    }

    static boolean knownTransformations(String target, List<ITransformerActivity> activities) {
        return knownTransformations(target, activities, null);
    }

    static boolean knownTransformations(String target, List<ITransformerActivity> activities, Set<String> applied) {
        boolean mixin = false;
        boolean known = false;
        for (var activity : activities) {
            if (activity.getType() == ITransformerActivity.Type.REASON) continue;
            if (activity.getType() != ITransformerActivity.Type.PLUGIN) return false;
            var detail = activity.getContext();
            switch (detail[0]) {
                case "accesstransformer", "runtimedistcleaner" -> { }
                case "mixin" -> {
                    mixin = true;
                    if (detail.length == 2 && (detail[1].equals("A") || detail[1].equals("B"))) continue;
                    if (detail.length != 3 || !detail[1].equals("APP") || !knownMixin(target, detail[2])) return false;
                    known = true;
                }
                default -> { return false; }
            }
        }
        if (applied == null) return !mixin || known;
        if (applied.isEmpty()) return !mixin;
        if (target.equals(CACHED_OBJECT)) return applied.equals(Set.of(
                "dev.qther.invasiveopts.mixin.placebo.streamless_hashing.CachedObjectMixin"));
        return target.equals(AFFIX_HELPER) && applied.equals(Set.of(
                "plus.dragons.createenchantmentindustry.integration.apotheosis.mixin.apotheosis.AffixHelperMixin"));
    }

    private static final String AFFIX_HELPER = "dev.shadowsoffire.apotheosis.affix.AffixHelper";
    private static final String CACHED_OBJECT = "dev.shadowsoffire.placebo.util.CachedObject";
    private static final String HASH_MIXIN = "invasiveopts.mixins.json:placebo.streamless_hashing.CachedObjectMixin from mod invasiveopts";

    private static boolean knownMixin(String target, String mixin) {
        return switch (target) {
            case CACHED_OBJECT -> mixin.equals(HASH_MIXIN);
            // Checked separately by affix-cei (handler and the absent-component branch of its delegate).
            case AFFIX_HELPER -> mixin.equals(
                    "create_enchantment_industry.apotheosis.mixins.json:apotheosis.AffixHelperMixin from mod create_enchantment_industry");
            default -> false;
        };
    }

    private static Map<String, List<Probe>> load() {
        var profiles = new HashMap<String, List<Probe>>();
        try (var source = LootGuardEvidence.class.getResourceAsStream(RESOURCE)) {
            if (source == null) return Map.of();
            try (var rows = new BufferedReader(new InputStreamReader(source, StandardCharsets.UTF_8))) {
                for (String line; (line = rows.readLine()) != null;) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    var cols = line.split("\t", -1);
                    if (cols.length != 7 || !cols[6].matches("[0-9a-f]{64}")) return Map.of();
                    Set<Integer> cuts = cols[5].isEmpty() ? Set.of() : Arrays.stream(cols[5].split(","))
                            .map(Integer::parseInt).collect(Collectors.toUnmodifiableSet());
                    profiles.computeIfAbsent(cols[0], k -> new ArrayList<>())
                            .add(new Probe(cols[1], cols[2], cols[3], cols[4], cuts, cols[6]));
                }
            }
            return Map.copyOf(profiles);
        } catch (IOException | RuntimeException invalid) {
            return Map.of();
        }
    }

    private LootGuardEvidence() {}
}
