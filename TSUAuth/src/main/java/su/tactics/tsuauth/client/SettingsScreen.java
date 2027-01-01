package su.tactics.tsuauth.client;

import java.io.IOException;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import su.tactics.tsuauth.ClientSettings;

final class SettingsScreen extends Screen {
    private final Screen parent;
    private ClientSettings settings;
    private MultiLineLabel info;
    private Component error;

    SettingsScreen(Screen parent) {
        super(tr("title"));
        this.parent = parent;
    }
    static Component tr(String key, Object... args) {
        return Component.translatable("tsuauth.settings." + key, args);
    }

    @Override protected void init() {
        if (settings == null) {
            try { settings = ClientSettings.load(minecraft.gameDirectory.toPath()); error = null; }
            catch (IOException ex) { error = tr("load_error", ClientSettings.FILE, ClientSettings.REALMS_FILE); }
        }
        int w = Math.min(width - 32, 360), x = (width - w) / 2;
        if (settings != null) {
            String mode = settings.perServer() ? "per_server" : "global";
            addRenderableWidget(Button.builder(tr(mode), b -> {
                settings = settings.withPerServer(!settings.perServer());
                error = null;
                rebuildWidgets();
            }).bounds(x, 34, w, 20).build());
            addRenderableWidget(Button.builder(tr(settings.checkHost() ? "host_on" : "host_off"), b -> {
                settings = settings.withHostCheck(!settings.checkHost());
                error = null;
                rebuildWidgets();
            }).bounds(x, 58, w, 20).build());
            if (settings.perServer()) {
                addRenderableWidget(Button.builder(tr("aliases"), b -> minecraft.setScreen(
                        new AliasScreen(this, settings, result -> settings = result))
                ).bounds(x, 82, w, 20).build());
            }
            info = MultiLineLabel.create(font, w, tr(mode + "_info"), tr("login_info"), tr("key_info"), tr("binding_info"));
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            try { settings.save(minecraft.gameDirectory.toPath()); onClose(); }
            catch (IOException ex) { error = tr("save_error", ClientSettings.FILE); }
        }).bounds(x, height - 28, w / 2 - 2, 20).build()).active = settings != null;
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                .bounds(width / 2 + 2, height - 28, w / 2 - 2, 20).build());
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        g.drawCenteredString(font, title, width / 2, 13, 0xffffff);
        int y = settings != null && settings.perServer() ? 113 : 89;
        if (error != null) MultiLineLabel.create(font, error, width - 32).renderCentered(g, width / 2, y, 10, 0xffaaaa);
        else if (info != null) info.renderCentered(g, width / 2, y, 10, 0xdddddd);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
