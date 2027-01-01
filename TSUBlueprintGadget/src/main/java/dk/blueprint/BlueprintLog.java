package dk.blueprint;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

final class BlueprintLog {
    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue DEBUG;

    static {
        var builder = new ModConfigSpec.Builder();
        DEBUG = builder.comment("Журнал обмена и синхронизации, без содержимого моделей.")
                .define("debugLogging", false);
        SPEC = builder.build();
    }

    static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, SPEC);
    }

    static void debug(String format, Object... args) {
        if (SPEC.isLoaded() && DEBUG.getAsBoolean()) {
            LogUtils.getLogger().info("[blueprint_gadget] " + format, args);
        }
    }
}
