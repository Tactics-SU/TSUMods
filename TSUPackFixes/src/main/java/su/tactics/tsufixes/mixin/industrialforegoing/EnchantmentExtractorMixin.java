package su.tactics.tsufixes.mixin.industrialforegoing;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Port of Dima's IF Curse Fix 1.0.1 for IF 3.6.39; keep its private tag ID for parity. */
@Pseudo
@Mixin(targets = "com.buuz135.industrial.block.misc.tile.EnchantmentExtractorTile", remap = false)
abstract class EnchantmentExtractorMixin {
    @Unique private static final TagKey<Enchantment> tsufixes$extractorExcluded = TagKey.create(
            Registries.ENCHANTMENT, ResourceLocation.fromNamespaceAndPath("ifcursefix", "never_curse"));

    // Only the two synthetic predicates, not getEnchantmentXp, which reads the same field.
    @Redirect(method = {"lambda$onFinish$8", "lambda$removeEnchantments$11"},
            at = @At(value = "FIELD", opcode = 178,
                    target = "Lnet/minecraft/tags/EnchantmentTags;CURSE:Lnet/minecraft/tags/TagKey;"),
            require = 2, allow = 2)
    private static TagKey<Enchantment> tsufixes$extractorExclusionTag() {
        return tsufixes$extractorExcluded;
    }
}
