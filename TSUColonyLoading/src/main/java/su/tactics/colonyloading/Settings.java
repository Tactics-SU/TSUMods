package su.tactics.colonyloading;

import java.util.List;
import net.neoforged.neoforge.common.ModConfigSpec;

final class Settings {
    static final List<String> RANKS = List.of("owner", "officer", "friend");
    // NeoForge validates absent config entries as null when it creates a fresh file.
    private static boolean validRank(Object value) { return value instanceof String s && RANKS.contains(s); }
    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder().push("colony_chunk_loading");
    static final ModConfigSpec.BooleanValue ENABLED = B.define("enabled", true);
    static final ModConfigSpec.BooleanValue DEFAULT_ON = B.define("default_colony_enabled", false);
    static final ModConfigSpec.IntValue LOCAL = B.defineInRange("max_chunks_per_colony", 0, 0, Integer.MAX_VALUE);
    static final ModConfigSpec.IntValue GLOBAL = B.defineInRange("max_chunks_global", 0, 0, Integer.MAX_VALUE);
    static final ModConfigSpec.ConfigValue<String> DEFAULT_RANK = B.define("default_minimum_rank", "officer", Settings::validRank);
    static final ModConfigSpec.BooleanValue OWNER_RANK = B.define("allow_owner_change_rank", true);
    static final ModConfigSpec.ConfigValue<List<? extends String>> ALLOWED = B.defineListAllowEmpty("allowed_minimum_ranks", RANKS, () -> "owner", Settings::validRank);
    static final ModConfigSpec.IntValue LEVEL = B.defineInRange("minimum_townhall_level", 1, 0, Integer.MAX_VALUE);
    static final ModConfigSpec.IntValue GRACE = B.defineInRange("logout_grace_ticks", 1200, 0, Integer.MAX_VALUE);
    static final ModConfigSpec.IntValue INTERVAL = B.defineInRange("reconcile_interval_ticks", 100, 1, Integer.MAX_VALUE);
    static final ModConfigSpec.IntValue BUDGET = B.defineInRange("max_ticket_additions_per_tick_global", 8, 1, Integer.MAX_VALUE);
    static final ModConfigSpec.BooleanValue ENTITIES = B.define("force_entity_ticking", true);
    static final ModConfigSpec.BooleanValue LOG = B.define("log_state_changes", true);
    static final ModConfigSpec SPEC = B.pop().build();
}
