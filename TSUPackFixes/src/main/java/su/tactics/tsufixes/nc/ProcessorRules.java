package su.tactics.tsufixes.nc;

import java.util.Set;

public final class ProcessorRules {
    public static final int INPUT_MB = 8_000;
    public static final long BASE_FE = 10_000;
    public static final long UPGRADE_FE = 50_000;
    public static final String CHEMICAL = "chemical_reactor";
    public static final String BORAX_RECIPE = "tsu:nc/irradiated_borax_solution";

    // Stock processors with an ENERGY catalyst: 19 proc() entries + these 3.
    public static final Set<String> FE = Set.of("manufactory", "alloy_smelter", "assembler", "centrifuge",
            CHEMICAL, "crystallizer", "decay_hastener", "electrolyzer", "extractor", "fluid_enricher",
            "fluid_infuser", "fuel_reprocessor", "ingot_former", "isotope_separator", "melter",
            "pressurizer", "rock_crusher", "supercooler", "subatomic_liquifier", "gas_scrubber", "pump", "analyzer");

    private ProcessorRules() {}
}
