package su.tactics.tsuunifiedfluids.mixin;

import java.util.List;
import java.util.Map;
import java.util.Set;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import su.tactics.tsuunifiedfluids.compat.CreatingSpaceCompat;
import su.tactics.tsuunifiedfluids.config.RuleSet;

/**
 * Compat mixins apply only when their rule is active. Must not touch Minecraft classes (too early).
 */
public final class TSUUnifiedFluidsMixinPlugin implements IMixinConfigPlugin {
    /**
     * mixin class (relative to the mixin package) -> {mod id that must be loaded, merged fluid that must be active}.
     * {@code "ns:*"} means "any fluid of that namespace is merged".
     */
    private static final Map<String, String[]> COMPAT = Map.of(
            "compat.create.AllFluidsMixin", new String[] {"create", "create:honey"},
            "compat.mi.EuProductionMapBuilderMixin", new String[] {"modern_industrialization", "modern_industrialization:*"});
    /** Library mixins (no mod id of their own): applied only when at least one rule is active. */
    private static final Set<String> LIBRARY = Set.of("compat.registrate.RegistrationMixin");

    private static final String CS_MARKER = "compat.creatingspace.FluidInitMixin";

    private RuleSet rules;
    private String mixinPackage;

    @Override
    public void onLoad(String mixinPackage) {
        this.mixinPackage = mixinPackage + ".";
        LoadingModList list = LoadingModList.get();
        if (list == null) throw new IllegalStateException("TSUUnifiedFluids: mod list unavailable during mixin selection");
        if (list.getModFileById("unifiedfluids") != null) {
            throw new IllegalStateException("TSUUnifiedFluids replaces Unified Fluids. Remove the old unifiedfluids JAR.");
        }
        this.rules = RuleSet.startup(FMLPaths.CONFIGDIR.get(), id -> list.getModFileById(id) != null);
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String name = mixinClassName.substring(mixinPackage.length());
        if (LIBRARY.contains(name)) {
            return !rules.rules().isEmpty();
        }
        if (CS_MARKER.equals(name)) {
            return CreatingSpaceCompat.TARGET.equals(targetClassName)
                    && LoadingModList.get().getModFileById("creatingspace") != null
                    && CreatingSpaceCompat.isActive(rules);
        }
        String[] req = COMPAT.get(name);
        if (req == null) {
            return true;
        }
        LoadingModList list = LoadingModList.get();
        return list != null && list.getModFileById(req[0]) != null && rules.isMerged(req[1]);
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if ((mixinPackage + CS_MARKER).equals(mixinClassName)) {
            CreatingSpaceCompat.widenFluidTypes(targetClass);
        }
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
