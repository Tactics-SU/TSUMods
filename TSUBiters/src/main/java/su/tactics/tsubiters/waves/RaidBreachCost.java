package su.tactics.tsubiters.waves;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Server-side estimate for a local passage, never a permission to hit a block. */
public final class RaidBreachCost {
    private static final Pattern ENTRY = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+=[1-9][0-9]{0,8}");
    private final Map<String, Integer> overrides;
    private final double multiplier;

    public static boolean validEntry(Object entry) {
        return entry instanceof String s && ENTRY.matcher(s).matches()
                && Integer.parseInt(s.substring(s.indexOf('=') + 1)) <= Integer.MAX_VALUE / RaidSiteHit.DAMAGE;
    }

    public RaidBreachCost(double multiplier, List<? extends String> entries) {
        if (!Double.isFinite(multiplier) || multiplier <= 0) throw new IllegalArgumentException("raid hardness multiplier");
        this.multiplier = multiplier;
        var values = new HashMap<String, Integer>();
        for (String entry : entries) {
            if (!validEntry(entry)) throw new IllegalArgumentException("invalid raid bite override");
            int sep = entry.indexOf('=');
            values.put(entry.substring(0, sep), Integer.parseInt(entry.substring(sep + 1)));
        }
        overrides = Map.copyOf(values);
    }

    /** Zero means forbidden, including values that cannot be represented in the shared HP ledger. */
    int hp(String id, float hardness) {
        if (!Float.isFinite(hardness) || hardness < 0) return 0;
        Integer fixed = overrides.get(id);
        double bites = fixed != null ? fixed : Math.max(1, Math.ceil(multiplier * hardness));
        return bites > Integer.MAX_VALUE / RaidSiteHit.DAMAGE ? 0 : (int)bites * RaidSiteHit.DAMAGE;
    }

    /** One cell at a time: only confirmed contacts can help with that cell. */
    static long ticks(int bites, int contacts, int windup, int period) {
        if (bites <= 0 || contacts <= 0 || windup <= 0 || period < windup) throw new IllegalArgumentException();
        return windup + (long)((bites - 1) / contacts) * period;
    }

    /** Compare extra walking time with remaining work, not the entire walk with the first bite. */
    static boolean bypass(boolean complete, double length, double direct, double blocksPerTick, long workTicks) {
        return complete && Double.isFinite(length) && length >= 0 && Double.isFinite(direct) && direct >= 0
                && Double.isFinite(blocksPerTick) && blocksPerTick > 0 && workTicks >= 0
                && length - direct <= blocksPerTick * workTicks;
    }
}
