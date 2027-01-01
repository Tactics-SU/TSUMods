package su.tactics.tsufixes.mixin.exmi;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Extra Mod Integrations: PneumaticCraft 1.0.3 was compiled against a PneumaticCraft whose
 * {@code HeatUtil.formatHeatString(String)} returned {@code Component}; current PNC returns {@code MutableComponent},
 * so the call throws NoSuchMethodError and every EMI recipe with a temperature gauge (Refinery, Thermopneumatic
 * Plant, …) shows "render error". Re-implement the call (same text as PNC) without touching PNC at compile time.
 * The client-only plugin gate checks installed mods; require=0 skips an absent legacy call.
 */
@Pseudo
@Mixin(targets = "com.kneelawk.exmi.pneumaticcraft.recipe.AbstractPNCEmiRecipe", remap = false)
public abstract class AbstractPNCEmiRecipeMixin {
    @Redirect(method = "addTemperatureGauge", require = 0,
            at = @At(value = "INVOKE",
                    target = "Lme/desht/pneumaticcraft/common/heat/HeatUtil;formatHeatString(Ljava/lang/String;)Lnet/minecraft/network/chat/Component;"))
    private static Component tsufixes$formatHeatString(String temp) {
        return Component.translatable("pneumaticcraft.waila.temperature").append(ChatFormatting.WHITE + temp).withStyle(ChatFormatting.GRAY);
    }
}
