package su.tactics.tsuauth.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.*;
import net.minecraft.network.chat.*;
import su.tactics.tsuauth.KnownHosts;

public final class HostPrompt {
    private HostPrompt() {}
    public static void show(Minecraft game, KnownHosts.Change change) {
        Screen back = game.screen;
        var title = Component.translatable("tsuauth.host.title");
        var prompt = new ConfirmScreen(accept -> {
            if (!accept) { game.setScreen(back); return; }
            Component status;
            try {
                KnownHosts.accept(change);
                status = Component.translatable("tsuauth.host.saved");
            } catch (Exception failure) { status = Component.translatable("tsuauth.host.error"); }
            game.setScreen(new DisconnectedScreen(new TitleScreen(), title, status));
        }, title, Component.translatable("tsuauth.host.change", change.address(), change.previous(), change.offered()),
                Component.translatable("tsuauth.host.accept"), CommonComponents.GUI_CANCEL);
        game.setScreen(prompt);
        prompt.setDelay(30);
    }
}
