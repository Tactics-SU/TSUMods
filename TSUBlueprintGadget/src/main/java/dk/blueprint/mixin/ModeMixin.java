package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.setup.BG2DataComponents;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.modes.BaseMode;
import com.direwolf20.buildinggadgets2.util.modes.Paste;

import dk.blueprint.Blueprint;
import dk.blueprint.Construction;

import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = GadgetNBT.class, remap = false)
abstract class ModeMixin {
    @Inject(method = "setMode", at = @At("RETURN"))
    private static void blueprint$remember(ItemStack stack, BaseMode mode, CallbackInfo ci) {
        Construction.remember(stack, mode);
    }

    // Новые гаджеты и предметы до 0.7 начинают с библиотеки. Явный выбор хранит сам BG2.
    @Inject(method = "getMode", at = @At("HEAD"), cancellable = true)
    private static void blueprint$defaultMode(ItemStack stack, CallbackInfoReturnable<BaseMode> result) {
        if (dk.blueprint.GadgetMode.TERRAIN.matches(stack)) {
            result.setReturnValue(dk.blueprint.TerrainMode.INSTANCE);
            return;
        }
        BaseMode shape = Construction.current(stack);
        if (shape != null) result.setReturnValue(shape);
        else if (stack.getItem() instanceof Blueprint.Gadget
                && stack.getOrDefault(BG2DataComponents.GADGET_MODE, "").isEmpty())
            result.setReturnValue(new Paste());
    }
}
