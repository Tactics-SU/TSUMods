package su.tactics.tsuwrench.mixin;

import net.neoforged.neoforge.common.NeoForgeEventHandler;
import net.neoforged.neoforge.common.loot.LootModifierManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(NeoForgeEventHandler.class)
public interface LootModifierManagerAccess {
    @Invoker("getLootModifierManager")
    static LootModifierManager tsuwrench$active() { throw new IllegalStateException("mixin not applied"); }
}
