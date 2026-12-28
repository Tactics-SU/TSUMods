package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.client.screen.PasteGUI;
import com.direwolf20.buildinggadgets2.client.screen.widgets.GuiIncrementer;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Смещение вставки настраивают по голограмме в мире. */
@Mixin(value = PasteGUI.class, remap = false)
abstract class PasteGuiMixin extends Screen {
    @Shadow private List<GuiIncrementer> fields;

    protected PasteGuiMixin(Component title) {
        super(title);
    }

    // При смене масштаба BG2 1.3.9 повторно добавляет поля в собственный список.
    @Inject(method = "init()V", at = @At("HEAD"))
    private void blueprint$clearOldFields(CallbackInfo ci) {
        fields.clear();
    }

    // BG2 отдельно делит высоту пополам для полей с кнопками, заголовка и подписей осей.
    // Меняем только эти три вычисления. Реальные размеры экрана нужны фону и обработке мыши.
    @ModifyExpressionValue(method = {"init()V", "render", "drawLabel"}, require = 3,
            at = @At(value = "FIELD", target = "Lcom/direwolf20/buildinggadgets2/client/screen/PasteGUI;height:I"))
    private int blueprint$dockPaste(int screenHeight) {
        return 2 * (screenHeight - 40 - 8);
    }

    @Override
    protected void renderBlurredBackground(float partialTick) {
        // Голограмма остаётся резкой, пока игрок меняет смещение.
    }
}
