package su.tactics.retrogen;

import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/** Main-thread only. Share the expensive topological sort across rules and captures; neither
 * registry identity nor the current tick alone proves a tag-backed feature list unchanged. */
@SuppressWarnings("deprecation")
final class RulesFeatureOrder {
    private static final int ORES = GenerationStep.Decoration.UNDERGROUND_ORES.ordinal();
    private static final int UNDERGROUND = GenerationStep.Decoration.UNDERGROUND_DECORATION.ordinal();
    private static final ThreadLocal<WeakReference<RulesFeatureOrder>> LAST = new ThreadLocal<>();
    private final List<Holder<Biome>> possible;
    private final PlacedFeature[][][] inputs;
    private final Set<PlacedFeature> identities = Collections.newSetFromMap(new IdentityHashMap<>());
    private final boolean cacheable;
    private final Map<PlacedFeature, Set<Holder<Biome>>> active = new IdentityHashMap<>();
    private final Set<PlacedFeature> unsupportedSteps = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<PlacedFeature,Integer> featureSteps=new IdentityHashMap<>();
    record Placement(int step,int index,Set<Holder<Biome>> biomes) {}
    private List<FeatureSorter.StepFeatureData> sorted;

    static RulesFeatureOrder capture(ChunkGenerator gen) {
        var possible = List.copyOf(gen.getBiomeSource().possibleBiomes());
        var ref = LAST.get(); var last = ref == null ? null : ref.get();
        if (last != null && last.matches(gen, possible)) return last;
        var order = new RulesFeatureOrder(gen, possible);
        LAST.set(new WeakReference<>(order)); // no server/registry leak across shutdowns
        return order;
    }

    private RulesFeatureOrder(ChunkGenerator gen, List<Holder<Biome>> possible) {
        this.possible = possible;
        inputs = new PlacedFeature[possible.size()][][];
        for (int b = 0; b < inputs.length; b++) {
            var biome = possible.get(b); var steps = gen.getBiomeGenerationSettings(biome).features();
            inputs[b] = new PlacedFeature[steps.size()][];
            for (int i = 0; i < steps.size(); i++) {
                var fs = steps.get(i); var sequence = inputs[b][i] = new PlacedFeature[fs.size()];
                int n = 0;
                for (var h : fs) {
                    var f = sequence[n++] = h.value(); identities.add(f);
                    if(i==ORES || i==UNDERGROUND) {
                        Integer previous=featureSteps.putIfAbsent(f,i);
                        if(previous!=null && previous!=i) unsupportedSteps.add(f);
                        active.computeIfAbsent(f,ignored->new HashSet<>()).add(biome);
                    } else unsupportedSteps.add(f);
                }
            }
        }
        cacheable = distinctSortKeys();
    }

    // FeatureSorter numbers keys by PlacedFeature.equals, not identity. A mutable/custom
    // modifier changing equality could merge two nodes without replacing either object.
    // If this ever happens, fall back to sorting that capture (including the transition back).
    private boolean distinctSortKeys() { return new HashSet<>(identities).size() == identities.size(); }

    private boolean matches(ChunkGenerator gen, List<Holder<Biome>> now) {
        if (!cacheable || !possible.equals(now) || !distinctSortKeys()) return false;
        for (int b = 0; b < inputs.length; b++) {
            var rows = inputs[b]; var steps = gen.getBiomeGenerationSettings(now.get(b)).features();
            if (rows.length != steps.size()) return false;
            for (int i = 0; i < rows.length; i++) {
                var fs = steps.get(i); var old = rows[i];
                if (old.length != fs.size()) return false;
                int n = 0;
                for (var h : fs) if (old[n++] != h.value()) return false;
            }
        }
        return true;
    }

    Placement placement(ChunkGenerator gen,PlacedFeature f) {
        // Vanilla ores use UNDERGROUND_ORES in the Overworld and UNDERGROUND_DECORATION
        // in the Nether. A feature in multiple stages needs a different execution model.
        Rules.require(!unsupportedSteps.contains(f),"Ore is present in multiple or unsupported decoration steps");
        var biomes=active.getOrDefault(f,Set.of());
        int ordinal=featureSteps.getOrDefault(f,ORES);
        if(biomes.isEmpty()) return new Placement(ordinal,-1,biomes);
        for(var b:biomes) Rules.require(gen.getBiomeGenerationSettings(b).hasFeature(f),"Not an active biome feature");
        if(sorted==null) sorted=FeatureSorter.buildFeaturesPerStep(possible,b->gen.getBiomeGenerationSettings(b).features(),true);
        var step=sorted.get(ordinal);
        int i=step.indexMapping().applyAsInt(f);
        Rules.require(i>=0 && i<step.features().size() && step.features().get(i)==f,"Placed feature not uniquely indexed in decoration step "+ordinal);
        return new Placement(ordinal,i,biomes);
    }
}
