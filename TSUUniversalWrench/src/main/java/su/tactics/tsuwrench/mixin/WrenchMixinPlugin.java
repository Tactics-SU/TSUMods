package su.tactics.tsuwrench.mixin;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import su.tactics.tsuwrench.IndustrialCompatibility;
import su.tactics.tsuwrench.NcCompatibility;

public final class WrenchMixinPlugin implements IMixinConfigPlugin {
    @Override public boolean shouldApplyMixin(String target, String mixin) {
        return switch (mixin.substring(mixin.lastIndexOf('.') + 1)) {
            // External paths use the native player break transaction even with no NC/MI installed.
            case "RightClickMixin", "FallbackDropMixin", "PlayerBreakMixin", "PackedPlacementGuard", "StandingAndWallBlockItemAccessor",
                    "CompositeLootConditionAccessor", "LootModifierManagerAccess" -> true;
            case "ProcessorDropsMixin" -> NcCompatibility.enabled();
            case "MiWrenchListenerMixin", "MiMachineDropsMixin", "MiMachinePlacementMixin", "MiPlaceTransactionMixin", "MiPackedBlockItemMixin", "MiHatchReferencesMixin" ->
                    IndustrialCompatibility.mi();
            default -> false;
        };
    }
    @Override public void onLoad(String pkg) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
