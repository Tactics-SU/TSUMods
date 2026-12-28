package su.tactics.tsuauth.client;

import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import su.tactics.tsuauth.ClientSettings;
import static su.tactics.tsuauth.client.SettingsScreen.tr;

/** Text remains a draft across resize. Done applies to the parent draft; Cancel/Escape discards it. */
final class AliasScreen extends Screen {
    private final Screen parent;
    private final ClientSettings settings;
    private final Consumer<ClientSettings> apply;
    private String draft;
    private boolean invalid;
    private MultiLineLabel instructions;

    AliasScreen(Screen parent, ClientSettings settings, Consumer<ClientSettings> apply) {
        super(tr("aliases"));
        this.parent = parent;
        this.settings = settings;
        this.apply = apply;
        this.draft = settings.aliasText();
    }

    @Override protected void init() {
        int w = Math.min(width - 32, 440), x = (width - w) / 2;
        instructions = MultiLineLabel.create(font, tr("alias_help"), w);
        int y = 34 + 10 * instructions.getLineCount();
        var editor = addRenderableWidget(new MultiLineEditBox(font, x, y, w, Math.max(22, height - 67 - y),
                tr("alias_example"), title));
        editor.setCharacterLimit(ClientSettings.MAX_ALIAS_CHARS);
        editor.setValue(draft);
        editor.setValueListener(text -> { draft = text; invalid = false; });
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            try { apply.accept(settings.withAliases(draft)); onClose(); }
            catch (IllegalArgumentException ex) { invalid = true; }
        }).bounds(x, height - 28, w / 2 - 2, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                .bounds(width / 2 + 2, height - 28, w / 2 - 2, 20).build());
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        g.drawCenteredString(font, title, width / 2, 10, 0xffffff);
        instructions.renderCentered(g, width / 2, 25, 10, 0xdddddd);
        if (invalid) MultiLineLabel.create(font, tr("alias_error"), width - 32)
                .renderCentered(g, width / 2, height - 55, 9, 0xffaaaa);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
