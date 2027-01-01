package su.tactics.tsuunifiedfluids.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Immutable startup plan. Safe to load before Minecraft classes are available. */
public final class RuleSet {
    public static final String FILE_NAME = "tsuunifiedfluids.json";
    private static final Logger LOG = LoggerFactory.getLogger("TSUUnifiedFluids");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Map<Path, RuleSet> STARTUP = new HashMap<>();

    /** Tags that must not pick up a canonical entry through a merged id (they hide, ban or otherwise exclude). */
    public static final List<String> DEFAULT_EXCLUDED_TAGS = List.of("c:hidden_from_recipe_viewers");

    private final List<Rule> rules;
    private final List<String> excludedTags;

    RuleSet(List<Rule> rules, List<String> excludedTags) {
        this.rules = List.copyOf(rules);
        this.excludedTags = List.copyOf(excludedTags);
    }

    public List<String> excludedTags() {
        return excludedTags;
    }

    /** Active rules: canonical mod present, at least one merged fluid from a present mod. */
    public List<Rule> rules() {
        return rules;
    }

    /** {@code fluidId} may be {@code "ns:*"}: true when any fluid of that namespace is merged. */
    public boolean isMerged(String fluidId) {
        String anyOf = fluidId.endsWith(":*") ? fluidId.substring(0, fluidId.length() - 1) : null;
        for (Rule r : rules) {
            for (FluidRef m : r.merge()) {
                if (anyOf != null ? m.fluid().startsWith(anyOf) : m.fluid().equals(fluidId)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Read and validate afresh. Does not write files or populate the runtime cache. */
    public static RuleSet load(Path configDir, Predicate<String> isModLoaded) {
        return RuleFiles.load(configDir, isModLoaded);
    }

    /** Mixin selection and registry suppression must both use the same first successful startup snapshot. */
    public static synchronized RuleSet startup(Path configDir, Predicate<String> isModLoaded) {
        return STARTUP.computeIfAbsent(configDir.toAbsolutePath().normalize(), dir -> {
            RuleFiles.migrateLocal(dir);
            return load(dir, isModLoaded);
        });
    }

    /** After the startup snapshot, generate defaults only for a fresh installation. */
    public static void writeDefaultIfMissing(Path configDir) {
        Path file = configDir.resolve(FILE_NAME);
        if (Files.exists(file)) return;
        JsonObject o = new JsonObject();
        JsonArray readme = new JsonArray();
        readme.add("TSUUnifiedFluids merges duplicate fluids. Merged fluids are not registered; their ids become aliases of the canonical fluid,");
        readme.add("so recipes, tags, tanks and saved worlds that use the old id get the canonical fluid instead.");
        readme.add("MUST be identical on server and clients. Changing rules on an existing world converts merged fluids once and for good.");
        readme.add("use_builtin_rules: apply the rules shipped with the mod (see the mod's README for the list).");
        readme.add("disabled_builtin_rules: canonical fluid ids of built-in rules to switch off, e.g. \"mekanism:steam\".");
        readme.add("disabled_rules: locally disable a group, including a group supplied by the pack.");
        readme.add("rules: your own rules. {\"canon\": \"mod_a:x\", \"merge\": [\"mod_b:x\", \"mod_c:y\"]}. A rule with the same canon replaces the lower-layer group.");
        readme.add("alias_excluded_tags: tags where an entry naming a merged id is dropped instead of meaning the canonical fluid (e.g. a mod hiding its own copy from recipe viewers).");
        readme.add("A merge entry may be an object to override derived sibling ids: {\"fluid\": \"mod_b:x_still\", \"flowing\": \"mod_b:x_flowing\", \"block\": \"mod_b:x_block\", \"bucket\": \"mod_b:x_bucket\", \"type\": \"mod_b:x\"}; null disables one.");
        o.add("_readme", readme);
        o.addProperty("use_builtin_rules", true);
        o.add("disabled_builtin_rules", new JsonArray());
        o.add("disabled_rules", new JsonArray());
        o.add("rules", new JsonArray());
        JsonArray excludedTags = new JsonArray();
        DEFAULT_EXCLUDED_TAGS.forEach(excludedTags::add);
        o.add("alias_excluded_tags", excludedTags);
        try {
            Files.createDirectories(configDir);
            Files.writeString(file, GSON.toJson(o), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException ignored) {
            // A concurrently created config belongs to its author.
        } catch (IOException ex) {
            LOG.warn("Could not write default config {}: {}", file, ex.toString());
        }
    }
}
