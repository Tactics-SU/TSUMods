package su.tactics.tsuwrench.mixin;

import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.loot.LootModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LootModifier.class)
public interface LootModifierAccessor {
    @Accessor("conditions")
    LootItemCondition[] tsuwrench$conditions();
}
