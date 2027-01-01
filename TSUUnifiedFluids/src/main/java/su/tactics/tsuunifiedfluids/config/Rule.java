package su.tactics.tsuunifiedfluids.config;

import java.util.List;

/**
 * Merge every fluid in {@link #merge} into {@link #canon}.
 *
 * @param canon  the fluid that stays registered
 * @param merge  fluids whose registration is suppressed and whose ids become aliases of the canon
 * @param source origins (file and rule position) of the effective definition, for logs
 */
public record Rule(FluidRef canon, List<FluidRef> merge, String source) {
    public Rule {
        merge = List.copyOf(merge);
    }
}
