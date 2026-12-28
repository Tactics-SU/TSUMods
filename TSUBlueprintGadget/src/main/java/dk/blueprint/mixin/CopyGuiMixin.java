package dk.blueprint.mixin;

import com.direwolf20.buildinggadgets2.client.screen.CopyGUI;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** В Adjust selection границы выделения в мире нужны для проверки координат. */
@Mixin(value = CopyGUI.class, remap = false)
abstract class CopyGuiMixin extends Screen {
    @Shadow private int y;

    protected CopyGuiMixin(Component title) {
        super(title);
    }

    // BG2 1.3.9 выводит заголовок на y - 80, а кнопки заканчиваются на y + 40.
    // Меняем общую координату до создания полей, чтобы с ними переехали и зоны клика.
    @Inject(method = "init()V", at = @At(value = "FIELD",
            target = "Lcom/direwolf20/buildinggadgets2/client/screen/CopyGUI;y:I",
            opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER))
    private void blueprint$dockSelection(CallbackInfo ci) {
        y = height - 40 - 8;
    }

    @Override
    protected void renderBlurredBackground(float partialTick) {
        // Пропускаем только размытие этого экрана. Отрисовка меню остаётся у Screen.
    }
}
