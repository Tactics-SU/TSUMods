package su.tactics.tsufixes;

import net.neoforged.fml.common.Mod;

/** All fixes are mixins (see tsufixes.mixins.json); this class only marks the mod. */
@Mod(TsuFixes.MOD_ID)
public final class TsuFixes {
    public static final String MOD_ID = "tsufixes";

    public TsuFixes() {
        org.slf4j.LoggerFactory.getLogger(MOD_ID).info("TSU Pack Fixes initializing");
    }
}
