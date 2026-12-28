package su.tactics.tsubiters;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.ModConfigSpec;
import su.tactics.tsubiters.waves.RaidBreachCost;
import su.tactics.tsubiters.waves.RaidTargets;
import su.tactics.tsubiters.waves.SwarmMap;

/** Server settings for navigation and future horde marches. */
public final class NavigationConfig {
    static final ModConfigSpec SPEC;
    private static final ModConfigSpec.IntValue PATH_CACHE_TTL_TICKS;
    private static final ModConfigSpec.BooleanValue PHYSICAL_MARCH_WITHOUT_PLAYERS;
    private static final ModConfigSpec.EnumValue<GroupRoutePlanner> GROUP_ROUTE_PLANNER;
    private static final ModConfigSpec.ConfigValue<String> SURFACE_ALGORITHM;
    private static final ModConfigSpec.DoubleValue MARCH_SPEED, CATCH_UP_SPEED;
    private static final ModConfigSpec.BooleanValue SWARM_MICRO, SWARM_LOCAL, SWARM_TAIL;
    public record Corrections(boolean micro,boolean local,boolean tail) {
        public boolean enabled() { return micro || local || tail; }
    }
    public static Corrections corrections() {
        return SPEC.isLoaded() ? new Corrections(SWARM_MICRO.get(),SWARM_LOCAL.get(),SWARM_TAIL.get())
                : new Corrections(false,false,false);
    }
    private static final ModConfigSpec.ConfigValue<List<? extends String>> MACHINE_TYPES;
    private static final ModConfigSpec.IntValue RAID_RADIUS, MACHINE_HP;
    public static final String CLASSIC = "tsubiters:classic";
    public record MarchSettings(ResourceLocation algorithm, double speed, double catchUpSpeed) {}
    private static final ModConfigSpec.BooleanValue WAVE_BREACH_ENABLED, WAVE_GROUP_BREACH_ENABLED;
    private static final ModConfigSpec.IntValue WAVE_BREACH_CHANCE, WAVE_BREACH_ATTEMPTS, WAVE_BREACH_STALL;
    private static final ModConfigSpec.ConfigValue<List<? extends String>> WAVE_BREACH_BLOCKS;
    private static final double DEFAULT_RAID_HARDNESS_MULTIPLIER = 2;
    private static final ModConfigSpec.DoubleValue RAID_BREACH_HARDNESS_MULTIPLIER;
    private static final ModConfigSpec.ConfigValue<List<? extends String>> RAID_BREACH_BITE_OVERRIDES;
    private static final int DEFAULT_SQUAREMAP_INTERVAL = 20;
    private static final ModConfigSpec.EnumValue<SwarmMap.Mode> SQUAREMAP_MODE;
    private static final ModConfigSpec.IntValue SQUAREMAP_INTERVAL;
    private static final int DEFAULT_XAERO_INTERVAL = 20;
    private static final ModConfigSpec.EnumValue<SwarmMap.Mode> XAERO_MODE;
    private static final ModConfigSpec.IntValue XAERO_INTERVAL;

    public record WaveBreachSettings(boolean enabled, int chancePercent, int failedAttempts, int noProgressTicks,
                                     List<? extends String> blocks) {
        public WaveBreachSettings { blocks = List.copyOf(blocks); }
    }

    public enum GroupRoutePlanner { TSU, MINECRAFT, AUTO }
    private static final ModConfigSpec.BooleanValue BREAK_BLOCKING_STRUCTURES;
    private static final ModConfigSpec.BooleanValue DROP_BROKEN_BLOCKS;
    private static final ModConfigSpec.ConfigValue<List<? extends String>> STRUCTURE_BLOCKS;
    private static final ModConfigSpec.ConfigValue<List<? extends String>> CLAIM_STRUCTURE_BLOCKS;

    static {
        var builder = new ModConfigSpec.Builder();
        builder.push("navigation");
        PATH_CACHE_TTL_TICKS = builder.comment(
                "Lifetime in server game ticks of a route-cache entry; 0 disables reuse.",
                "An entry expires at age >= lifetime. Reserved for route reuse; no cache is active.",
                "To apply edits reliably, stop the server, edit this file, then restart. No client edit needed.")
                .defineInRange("pathCacheTtlTicks", 20, 0, Integer.MAX_VALUE);
        builder.pop();
        builder.push("horde");
        SWARM_MICRO=builder.comment("Swarm Flow: allow a verified 0.35 block nudge after 16 stalled drives.").define("swarmMicro",false);
        SWARM_LOCAL=builder.comment("Swarm Flow: allow a verified local 1.5 block correction after 44 stalled drives.").define("swarmLocal",false);
        SWARM_TAIL=builder.comment("Swarm Flow: allow a verified unseen catch-up of at most 6 blocks after 48 stalled drives.").define("swarmTail",false);
        PHYSICAL_MARCH_WITHOUT_PLAYERS = builder.comment(
                "For manually ordered waves: allow a small transient ticking window outside player simulation.",
                "False issues no wave tickets; waits or times out where the world is not already ticking. No virtual march.",
                "Captured when a series starts. This setting alone does not start waves or hold chunks.")
                .define("physicalMarchWithoutPlayers", true);
        GROUP_ROUTE_PLANNER = builder.comment(
                "Flat group route only; independent of the surface movement algorithm.",
                "TSU = original search. MINECRAFT = native PathFinder on a bounded flat snapshot, no TSU fallback.",
                "AUTO = try Minecraft first, then TSU on the same snapshot with the remaining visit budget.",
                "Does not change local navigation, FOLLOW_RANGE, chunk readiness, or block breaking.")
                .defineEnum("groupRoutePlanner", GroupRoutePlanner.TSU);
        SURFACE_ALGORITHM = builder.comment("Default server movement strategy for new surface/towards orders (namespace:id).")
                .define("surfaceAlgorithm", CLASSIC, RaidTargets::validId);
        MARCH_SPEED = builder.comment("Movement speed multiplier for marching, not combat or deployment.")
                .defineInRange("marchSpeed", .90, .1, 2.0);
        CATCH_UP_SPEED = builder.comment("Absolute march multiplier for lagging members, not an additional multiplier.")
                .defineInRange("catchUpSpeed", 1.07, .1, 2.0);
        MACHINE_TYPES = builder.comment("Eligible machine block IDs. Empty disables machine raids. No automatic targeting.",
                "Requires explicit registration, original live block entity, physical contact and destruction permissions.")
                .defineListAllowEmpty("raidMachineBlocks", RaidTargets.DEFAULT_TYPES, () -> "minecraft:furnace", RaidTargets::validId);
        RAID_RADIUS = builder.comment("Commissioned targets and discovered obstacles: maximum 3D distance from the order, in blocks.")
                .defineInRange("raidRadius", RaidTargets.MAX_RADIUS, 1, RaidTargets.MAX_RADIUS);
        MACHINE_HP = builder.comment("Machine HP when the provider does not supply an explicit value.")
                .defineInRange("raidMachineHp", RaidTargets.DEFAULT_HP, 1, RaidTargets.MAX_HP);
        BREAK_BLOCKING_STRUCTURES = builder.comment("Allow eligible structures to be breached; mobGriefing still applies.")
                .define("breakBlockingStructures", NavigationConfig.class.getResource("development-breach.defaults") != null);
        DROP_BROKEN_BLOCKS = builder.comment("Drop loot from blocks destroyed by a TSUBiters breach.")
                .define("dropBrokenBlocks", false);
        STRUCTURE_BLOCKS = builder.comment("Recognize these materials even without a player placement record.",
                "Namespaced block IDs or #tags. Safe block types only. [] disables this list.")
                .defineListAllowEmpty("structureBlocks", List.of("#tsubiters:structures"), () -> "minecraft:bricks",
                        NavigationConfig::validMaterial);
        WAVE_BREACH_ENABLED = builder.comment("Individual flat one-layer passage for an ordered SMALL in trouble; no group breach.",
                "Requires breakBlockingStructures and vanilla mobGriefing. Settings captured at series start; disabling is honored immediately.")
                .define("waveBreachEnabled", true);
        WAVE_GROUP_BREACH_ENABLED = builder.comment("Experimental group passage on an already published flat leg. Off by default.",
                "Requires corroborated failures, breakBlockingStructures and vanilla mobGriefing. Replaces individual N4 for this series.")
                .define("waveGroupBreachEnabled", false);
        WAVE_BREACH_CHANCE = builder.comment("Percent to try once per proven episode, not once per tick.")
                .defineInRange("waveBreachChancePercent", 25, 0, 100);
        WAVE_BREACH_ATTEMPTS = builder.comment("Minimum terminal local refusals; preparation/waiting do not count.",
                "At most 3 ordinary plus 2 diagnostic goals; a given leg may offer fewer.")
                .defineInRange("waveBreachFailedAttempts", 3, 3, 5);
        WAVE_BREACH_STALL = builder.comment("Minimum contiguous ready ticks without useful forward progress.")
                .defineInRange("waveBreachNoProgressTicks", 40, 40, 120);
        WAVE_BREACH_BLOCKS = builder.comment("Explicit block IDs for individual march breach. Claims and combat materials do not grant permission.",
                "Only safe, full, inert cubes with bounded hardness. [] forbids all materials.")
                .defineListAllowEmpty("waveBreachBlocks", List.of("minecraft:stone"), () -> "minecraft:stone",
                        v -> v instanceof String s && !s.startsWith("#") && validMaterial(s));
        RAID_BREACH_HARDNESS_MULTIPLIER = builder.comment(
                "Registered machine assault only, without pre-registered obstacles. Captured at raid handoff.",
                "Bites = max(1, ceil(multiplier * hardness)); unbreakable blocks remain ineligible.")
                .defineInRange("raidBreachHardnessMultiplier", DEFAULT_RAID_HARDNESS_MULTIPLIER, Double.MIN_NORMAL, Double.MAX_VALUE);
        RAID_BREACH_BITE_OVERRIDES = builder.comment(
                "Attack cost overrides by exact block ID, e.g. minecraft:obsidian=40 (bites, not HP).",
                "Last entry for a duplicate ID wins. Overrides do not grant permission to break a block.")
                .defineListAllowEmpty("raidBreachBiteOverrides", List.of(), () -> "minecraft:obsidian=40", RaidBreachCost::validEntry);
        CLAIM_STRUCTURE_BLOCKS = builder.comment("Additional materials inside any FTB Chunks claim, regardless of owner.",
                "Namespaced block IDs or #tags. Safe block types only. [] disables this list.")
                .defineListAllowEmpty("claimStructureBlocks", List.of("#tsubiters:claimed_structures"),
                        () -> "minecraft:cobblestone", NavigationConfig::validMaterial);
        builder.pop();
        builder.push("squaremap");
        SQUAREMAP_MODE = builder.comment("Server map view for an optional separate bridge. OFF publishes nothing.",
                "RELEASE publishes only deduplicated chunk centers. DEBUG publishes precise march positions and diagnostics.",
                "Squaremap marker data is public, even for hidden layers. Enable DEBUG only on a private map.")
                .defineEnum("mode", SwarmMap.Mode.RELEASE);
        SQUAREMAP_INTERVAL = builder.comment("Minimum periodic map refresh interval in server ticks.")
                .defineInRange("updateIntervalTicks", DEFAULT_SQUAREMAP_INTERVAL, 1, Integer.MAX_VALUE);
        builder.pop();
        builder.push("xaero");
        XAERO_MODE = builder.comment("Swarm layer on the optional client-side Xaero World Map; independent of squaremap.",
                "RELEASE sends only deduplicated chunk centers. DEBUG sends detail only to explicit operators of level 2 or higher.",
                "Other players still receive RELEASE in DEBUG. OFF clears the layer for everyone.")
                .defineEnum("mode", SwarmMap.Mode.RELEASE);
        XAERO_INTERVAL = builder.comment("Periodic swarm snapshot interval in server ticks; access changes bypass the interval.")
                .defineInRange("updateIntervalTicks", DEFAULT_XAERO_INTERVAL, 1, Integer.MAX_VALUE);
        builder.pop();
        SPEC = builder.build();
    }

    private NavigationConfig() {}

    public static SwarmMap.Mode squaremapMode() {
        return SPEC.isLoaded() ? SQUAREMAP_MODE.get() : SwarmMap.Mode.OFF;
    }

    public static int squaremapIntervalTicks() {
        return SPEC.isLoaded() ? SQUAREMAP_INTERVAL.get() : DEFAULT_SQUAREMAP_INTERVAL;
    }

    public static SwarmMap.Mode xaeroMode() {
        return SPEC.isLoaded() ? XAERO_MODE.get() : SwarmMap.Mode.OFF;
    }

    public static int xaeroIntervalTicks() {
        return SPEC.isLoaded() ? XAERO_INTERVAL.get() : DEFAULT_XAERO_INTERVAL;
    }

    public static boolean breakBlockingStructures() {
        return SPEC.isLoaded() && BREAK_BLOCKING_STRUCTURES.get();
    }

    public static boolean dropBrokenBlocks() {
        return SPEC.isLoaded() && DROP_BROKEN_BLOCKS.get();
    }

    public static List<? extends String> structureBlocks() {
        return SPEC.isLoaded() ? STRUCTURE_BLOCKS.get() : List.of();
    }

    public static List<? extends String> claimStructureBlocks() {
        return SPEC.isLoaded() ? CLAIM_STRUCTURE_BLOCKS.get() : List.of();
    }

    private static boolean validMaterial(Object value) {
        if (!(value instanceof String text) || text.isEmpty()) return false;
        String id = text.charAt(0) == '#' ? text.substring(1) : text;
        int colon = id.indexOf(':');
        return colon > 0 && colon < id.length() - 1 && ResourceLocation.tryParse(id) != null;
    }

    public static int pathCacheTtlTicks() {
        return PATH_CACHE_TTL_TICKS.get();
    }

    /** Read after the server config is loaded, when planning an active march. */
    public static HordeMarchChunks.Mode hordeMarchMode() {
        return PHYSICAL_MARCH_WITHOUT_PLAYERS.get()
                ? HordeMarchChunks.Mode.PHYSICAL_WITHOUT_PLAYERS
                : HordeMarchChunks.Mode.PLAYERS_ONLY;
    }

    public static GroupRoutePlanner groupRoutePlanner() {
        return SPEC.isLoaded() ? GROUP_ROUTE_PLANNER.get() : GroupRoutePlanner.TSU;
    }

    public static MarchSettings marchSettings() {
        return SPEC.isLoaded() ? new MarchSettings(ResourceLocation.parse(SURFACE_ALGORITHM.get()), MARCH_SPEED.get(), CATCH_UP_SPEED.get())
                : new MarchSettings(ResourceLocation.parse(CLASSIC), .90, 1.07);
    }

    public static RaidTargets raidTargets() {
        return SPEC.isLoaded() ? RaidTargets.of(MACHINE_TYPES.get(), RAID_RADIUS.get(), MACHINE_HP.get())
                : RaidTargets.of(RaidTargets.DEFAULT_TYPES, RaidTargets.MAX_RADIUS, RaidTargets.DEFAULT_HP);
    }

    public static RaidBreachCost raidBreachCost() {
        return SPEC.isLoaded() ? new RaidBreachCost(RAID_BREACH_HARDNESS_MULTIPLIER.get(), RAID_BREACH_BITE_OVERRIDES.get())
                : new RaidBreachCost(DEFAULT_RAID_HARDNESS_MULTIPLIER, List.of());
    }

    public static boolean waveGroupBreachEnabled() {
        return SPEC.isLoaded() && WAVE_GROUP_BREACH_ENABLED.get();
    }

    public static boolean waveBreachEnabled() {
        return SPEC.isLoaded() && WAVE_BREACH_ENABLED.get();
    }

    public static WaveBreachSettings waveBreachSettings() {
        return SPEC.isLoaded() ? new WaveBreachSettings(waveBreachEnabled(), WAVE_BREACH_CHANCE.get(),
                WAVE_BREACH_ATTEMPTS.get(), WAVE_BREACH_STALL.get(), WAVE_BREACH_BLOCKS.get())
                : new WaveBreachSettings(true, 25, 3, 40, List.of("minecraft:stone"));
    }

    /** Age is elapsed server game ticks, not wall time; negative age is invalid. */
    public static boolean pathCacheAgeAllowsReuse(long ageTicks) {
        return ageTicks >= 0 && ageTicks < pathCacheTtlTicks();
    }
}
