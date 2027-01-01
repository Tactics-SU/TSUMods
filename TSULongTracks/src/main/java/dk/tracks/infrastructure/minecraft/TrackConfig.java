package dk.tracks.infrastructure.minecraft;

import dk.tracks.domain.GradeSettings;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class TrackConfig {
    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue DEBUG;
    private static final ModConfigSpec.IntValue LIMIT, RADIUS, PERSONAL, TICKET_INTERVAL, SCAN_BUDGET;
    private static final ModConfigSpec.ConfigValue<Integer> PREFERRED;

    static {
        var builder = new ModConfigSpec.Builder();
        DEBUG = builder.comment("Log changes to arc chunk tickets.").define("debugLogging", false);
        builder.push("placement");
        LIMIT = builder.comment("XZ limit in blocks for NEW connections. 0 keeps only the fixed XYZ safety limit.")
                .worldRestart().defineInRange("maxDistance", 0, 0, GradeSettings.MAX_DISTANCE);
        RADIUS = builder.comment("Initial bend radius in blocks. Also used by Reset.")
                .worldRestart().defineInRange("defaultRadius", GradeSettings.DEFAULT.radius(),
                        GradeSettings.MIN_RADIUS, GradeSettings.MAX_RADIUS);
        PERSONAL = builder.comment("Initial personal XZ limit. 0 means no extra limit.")
                .worldRestart().defineInRange("defaultDistance", 0, 0, GradeSettings.MAX_DISTANCE);
        PREFERRED = builder.comment("0 = automatic, 3..64 = 1:N, 65 = 5:32.")
                .worldRestart().define("defaultGrade", GradeSettings.DEFAULT.preferred(),
                        value -> value instanceof Integer n && GradeSettings.validPreference(n));
        builder.pop().push("chunks");
        SCAN_BUDGET = builder.comment("Maximum total networks, nodes and directed edges visited per tick.")
                .worldRestart().defineInRange("scanBudget", 8192, 64, 65536);
        TICKET_INTERVAL = builder.comment("Ticks between graph scans. Tickets expire after 40 ticks.")
                .worldRestart().defineInRange("refreshTicks", 10, 1, 20);
        builder.pop();
        SPEC = builder.build();
    }

    private TrackConfig() {}

    public static void register(ModContainer mod) {
        mod.registerConfig(ModConfig.Type.SERVER, SPEC);
    }

    public static GradeSettings defaults() {
        return SPEC.isLoaded() ? new GradeSettings(RADIUS.getAsInt(), PREFERRED.get(), PERSONAL.getAsInt())
                               : GradeSettings.DEFAULT;
    }

    public static boolean debugLogging() {
        return SPEC.isLoaded() && DEBUG.getAsBoolean();
    }

    public static int limit() {
        return SPEC.isLoaded() ? LIMIT.getAsInt() : 0;
    }

    public static int scanBudget() {
        return SPEC.isLoaded() ? SCAN_BUDGET.getAsInt() : 8192;
    }

    public static int refreshTicks() {
        return SPEC.isLoaded() ? TICKET_INTERVAL.getAsInt() : 10;
    }
}
