package dk.tracks.presentation.client;

import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackPlacement;
import dk.tracks.application.IGradePlayer;
import dk.tracks.application.IGradedCurve;
import dk.tracks.domain.GradeSettings;
import dk.tracks.domain.SmartGrade;
import dk.tracks.presentation.client.mixin.HoverAccess;
import dk.tracks.presentation.client.mixin.PlacementAccess;
import dk.tracks.presentation.network.GradeMode;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public final class GradeControls {
    private final Function<Player, IGradePlayer> players;
    private final Supplier<GradeSettings> defaults;
    private final IntSupplier limit;
    private final KeyMapping open =
            new KeyMapping("key.tsulongtracks.settings", GLFW.GLFW_KEY_G, "key.categories.gameplay");

    private GradeControls(Function<Player, IGradePlayer> players, Supplier<GradeSettings> defaults, IntSupplier limit) {
        this.players = players;
        this.defaults = defaults;
        this.limit = limit;
    }

    public static void register(IEventBus modBus, Function<Player, IGradePlayer> players,
            Supplier<GradeSettings> defaults, IntSupplier limit) {
        var controls = new GradeControls(players, defaults, limit);
        modBus.addListener(controls::keys);
        NeoForge.EVENT_BUS.register(controls);
    }

    private void keys(RegisterKeyMappingsEvent event) {
        open.setKeyConflictContext(new IKeyConflictContext() {
            @Override
            public boolean isActive() {
                return canOpen();
            }

            @Override
            public boolean conflicts(IKeyConflictContext other) {
                return other == this;
            }
        });
        event.register(open);
    }

    private boolean canOpen() {
        Minecraft mc = Minecraft.getInstance();
        return mc.screen == null && mc.getOverlay() == null && mc.player != null
                && players.apply(mc.player).holding();
    }

    @SubscribeEvent
    public void tick(ClientTickEvent.Post event) {
        while (open.consumeClick()) {
            if (canOpen()) {
                Minecraft mc = Minecraft.getInstance();
                mc.setScreen(new GradeScreen(players.apply(mc.player), defaults.get(), limit.getAsInt()));
            }
        }
    }

    private boolean active(Minecraft mc) {
        return mc.player != null && mc.screen == null && mc.options.keySprint.isDown()
                && players.apply(mc.player).selecting();
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public void scroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc) || event.getScrollDeltaY() == 0 || event.isLeftDown() || event.isRightDown()) {
            return;
        }
        event.setCanceled(true);
        var mode = new GradeMode(!players.apply(mc.player).enabled());
        players.apply(mc.player).setEnabled(mode.smart());
        TrackPlacement.cached = null;
        PacketDistributor.sendToServer(mode);
    }

    private static String blocks(double length) {
        return Math.abs(length - Math.rint(length)) < 1e-8 ? Long.toString(Math.round(length))
                                                           : String.format(java.util.Locale.ROOT, "%.2f", length);
    }

    @SubscribeEvent
    public void overlay(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ClientConfig.SHOW_HUD.get() || !active(mc) || mc.options.hideGui) {
            return;
        }
        boolean smart = players.apply(mc.player).enabled();
        MutableComponent text = Component.translatable(smart ? "tsulongtracks.mode.smart" : "tsulongtracks.mode.create",
                mc.options.keySprint.getTranslatedKeyMessage());
        TrackPlacement.PlacementInfo info = TrackPlacement.cached;
        if (smart && info != null) {
            BezierConnection curve = ((PlacementAccess) info).longTracks$curve();
            SmartGrade g = curve == null ? null : ((IGradedCurve) curve).longTracks$grade().orElse(null);
            if (g != null) {
                text.append("  ·  " + g.ratio() + "  [" + g.before + " + " + blocks(g.entryBend()) + " + "
                        + blocks(g.span - g.before - g.after - g.entryBend() - g.exitBend()) + " + "
                        + blocks(g.exitBend()) + " + " + blocks(g.after) + "]");
            } else if (curve != null) {
                text.append(Component.translatable("tsulongtracks.mode.fallback"));
            }
        }
        int limit = players.apply(mc.player).settings().cappedAt(this.limit.getAsInt()).maxDistance();
        int y = event.getGuiGraphics().guiHeight() / 2 - ClientConfig.HUD_OFFSET.getAsInt();
        GuiGraphics gui = event.getGuiGraphics();
        BlockPos target = HoverAccess.longTracks$target();
        TrackPlacement.ConnectingFrom from = mc.player.getMainHandItem().get(AllDataComponents.TRACK_CONNECTING_FROM);
        if (info != null && target != null && from != null) {
            double sq = GradeSettings.horizontalSquared(from.pos(), target);
            double distance = Math.sqrt(sq);
            String label = distance == Math.rint(distance)
                    ? Integer.toString((int) distance)
                    : String.format(java.util.Locale.ROOT, "%.2f", Math.ceil(distance * 100) / 100);
            if (limit > 0) {
                label += " / " + limit;
            }
            Component distanceText = Component.translatable("tsulongtracks.mode.distance", label);
            gui.drawCenteredString(mc.font, distanceText, gui.guiWidth() / 2, y - 12,
                    limit > 0 && sq > limit * limit ? 0xff7777 : 0xffe1a1);
        }
        gui.drawCenteredString(
                mc.font, text, gui.guiWidth() / 2, y, smart ? 0x89ffbc : 0xffffff);
    }
}
