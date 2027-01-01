package su.tactics.geocolonies;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Public for calls from the transformed MineColonies worker. */
public final class LuckyOre {
    private LuckyOre() {}
    private static final ModConfigSpec.Builder BUILDER=new ModConfigSpec.Builder();
    private static final ModConfigSpec.BooleanValue DISABLED=BUILDER
        .comment("Disable MineColonies lucky ore bonus for miners, with or without a project.")
        .define("disableLuckyOre",false);
    public static final ModConfigSpec SPEC=BUILDER.build();
    public static boolean disabled() { return DISABLED.get(); }
}
