package su.tactics.colonyloading.mixin;

import com.ldtteam.blockui.controls.ButtonImage;
import com.minecolonies.core.client.gui.townhall.WindowMainPage;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import su.tactics.colonyloading.client.LoadingPage;

@Mixin(value = WindowMainPage.class, remap = false)
public abstract class TownHallMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void tsucl$tab(BuildingTownHall.View hall, CallbackInfo ci) {
        var window = (WindowMainPage)(Object)this;
        var anchor = window.findPaneOfTypeByID("mercenaries", ButtonImage.class);
        ButtonImage tab = new ButtonImage();
        tab.setID("tsucl_open");
        tab.setImage(ResourceLocation.fromNamespaceAndPath("minecolonies","textures/gui/builderhut/builder_button_medium_large.png"));
        tab.setSize(anchor.getWidth(), anchor.getHeight());
        tab.setTextSize(anchor.getWidth(), anchor.getHeight());
        tab.setPosition(anchor.getX(), anchor.getY() + anchor.getHeight() + 3);
        tab.setColors(0x000000,0x68411d,0x555555);
        tab.setText(Component.translatable("tsucl.title"));
        tab.setHandler(button -> new LoadingPage(hall).open());
        window.addChild(tab);
    }
}
