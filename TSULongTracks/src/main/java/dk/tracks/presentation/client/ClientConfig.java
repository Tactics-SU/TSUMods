package dk.tracks.presentation.client;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class ClientConfig {
    private static final ModConfigSpec SPEC;
    static final ModConfigSpec.BooleanValue SHOW_HUD;
    static final ModConfigSpec.IntValue HUD_OFFSET, REFRESH, MARGIN, MANAGED_DISTANCE, SCAN_BUDGET;

    static {
        var builder = new ModConfigSpec.Builder();
        builder.push("preview");
        SHOW_HUD = builder.comment("Show mode, profile and distance while selecting a track.")
                .define("showHud", true);
        HUD_OFFSET = builder.comment("Height above the crosshair in GUI pixels.")
                .defineInRange("hudOffset", 38, 0, 150);
        builder.pop().push("render");
        SCAN_BUDGET = builder.comment("Maximum total networks, nodes and directed edges visited per tick.")
                .defineInRange("scanBudget", 8192, 64, 65536);
        REFRESH = builder.comment("Ticks between client graph scans. Lower values cost more CPU.")
                .defineInRange("refreshTicks", 5, 1, 20);
        MARGIN = builder.comment("Extra chunks around the render distance.")
                .defineInRange("marginChunks", 2, 1, 8);
        MANAGED_DISTANCE = builder.comment("Vanilla Create curves longer than this chord use graph rendering.",
                        "Smart grades always use graph rendering. Restart to rebuild Flywheel instances.")
                .gameRestart().defineInRange("managedDistance", 128, 16, 192);
        builder.pop();
        SPEC = builder.build();
    }

    private ClientConfig() {}

    public static void register(ModContainer mod) {
        mod.registerConfig(ModConfig.Type.CLIENT, SPEC);
    }
}
