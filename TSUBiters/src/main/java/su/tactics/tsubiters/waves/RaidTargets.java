package su.tactics.tsubiters.waves;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceLocation;

/** Server policy captured at commissioning. A matching type never authorizes a hit. */
public record RaidTargets(Set<ResourceLocation> types, int radius, int defaultHp) {
    public static final List<String> DEFAULT_TYPES = List.of("minecraft:furnace",
            "modern_industrialization:bronze_furnace", "mekanism:crusher");
    public static final int MAX_RADIUS = 24, MAX_HP = 1000, DEFAULT_HP = 32;

    public RaidTargets {
        types = Set.copyOf(types);
        if (radius < 1 || radius > MAX_RADIUS || defaultHp < 1 || defaultHp > MAX_HP)
            throw new IllegalArgumentException("raid target limits");
    }

    public static boolean validId(Object value) {
        return value instanceof String s && s.indexOf(':') > 0 && !s.endsWith(":") && ResourceLocation.tryParse(s) != null;
    }

    public static RaidTargets of(List<? extends String> ids, int radius, int hp) {
        if (!ids.stream().allMatch(RaidTargets::validId)) throw new IllegalArgumentException("expected namespace:block");
        return new RaidTargets(ids.stream().map(ResourceLocation::parse).collect(Collectors.toSet()), radius, hp);
    }

    public boolean accepts(ResourceLocation id) { return id != null && types.contains(id); }
    boolean inRange(double distanceSquared) { return distanceSquared >= 0 && distanceSquared <= radius * radius; }
}
