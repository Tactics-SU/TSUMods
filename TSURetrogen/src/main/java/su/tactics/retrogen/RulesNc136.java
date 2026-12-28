package su.tactics.retrogen;

import igentuman.nc.config.WorldGen;
import igentuman.nc.setup.level.ConfigurableOrePlacement;
import igentuman.nc.world.ConfigurableOreFeature;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;

/** Optional linkage: only entered after checking the loaded mod version. Audited against
 * NuclearCraft-1.21.1-1.3.6.jar (9b18b174db15fe3381690f8d17f0da92823b53fe17d09b36b09373da87aee78b).
 * ConfigurableOrePlacement chooses one inclusive Y for each attempt, keeping the INPUT X/Z;
 * ConfigurableOreFeature delegates to Feature.ORE with these targets, size and zero discard. */
final class RulesNc136 {
    record Settings(String material, int min, int max, int veins, OreConfiguration ore) {}

    static Settings capture(ConfiguredFeature<?, ?> configured, PlacementModifier placement, String material) {
        Rules.require(configured.feature().getClass() == ConfigurableOreFeature.class
                        && placement.getClass() == ConfigurableOrePlacement.class
                        && configured.config() instanceof ConfigurableOreFeature.Config,
                "Unrecognized NC ore implementation");
        var cfg = (ConfigurableOreFeature.Config) configured.config();
        Rules.require(cfg.material().equals(material), "NC placement/feature materials differ");
        Rules.require(WorldGen.SPEC != null && WorldGen.SPEC.isLoaded(), "NC worldgen config not loaded");
        var values = WorldGen.ORE_CONFIGS.get(material);
        Rules.require(values != null, "No active NC ore config for " + material);
        int min = values.minHeight().get(), max = values.maxHeight().get();
        int size = values.veinSize().get(), veins = values.veinsPerChunk().get();
        Rules.require(min >= -64 && min <= 320 && max >= -64 && max <= 320 && size >= 1 && size <= 64
                        && veins >= 0 && veins <= 32, "Invalid NC 1.3.6 runtime ore config: " + material);
        return new Settings(material, min, max, veins, new OreConfiguration(cfg.targets(), size));
    }

    private RulesNc136() {}
}
