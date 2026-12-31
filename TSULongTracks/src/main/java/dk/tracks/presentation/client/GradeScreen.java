package dk.tracks.presentation.client;

import com.simibubi.create.content.trains.track.TrackPlacement;
import dk.tracks.application.IGradePlayer;
import dk.tracks.domain.GradeSettings;
import dk.tracks.presentation.network.SettingsPayload;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public final class GradeScreen extends Screen {
    private static final String[] IDS = {"radius", "grade", "distance"};
    private static final int[] MIN = {GradeSettings.MIN_RADIUS, 0, 0};
    private static final int[] MAX = {
            GradeSettings.MAX_RADIUS, GradeSettings.FIVE_IN_32 - 1, GradeSettings.MAX_DISTANCE
    };
    private final EditBox[] fields = new EditBox[IDS.length];
    private final String[] draft = new String[IDS.length];
    private Button apply;
    private int x, y;

    private final IGradePlayer player;
    private final GradeSettings defaults;
    private final int serverLimit;

    GradeScreen(IGradePlayer player, GradeSettings defaults, int serverLimit) {
        super(tr("title"));
        this.player = player;
        this.defaults = defaults;
        this.serverLimit = serverLimit;
        load(player.settings());
    }

    private static Component tr(String id) {
        return Component.translatable("tsulongtracks.settings." + id);
    }

    private void load(GradeSettings s) {
        int[] values = {s.radius(), s.preferred(), s.maxDistance()};
        for (int i = 0; i < IDS.length; i++) {
            draft[i] = i == 1 && values[i] == GradeSettings.FIVE_IN_32 ? "5:32" : Integer.toString(values[i]);
            if (fields[i] != null) {
                fields[i].setValue(draft[i]);
            }
        }
    }

    private int number(int i) {
        String v = draft[i];
        if (i == 1 && v.equals("5:32")) {
            return GradeSettings.FIVE_IN_32;
        }
        return v.matches("[0-9]{1,3}") && Integer.parseInt(v) <= MAX[i] ? Integer.parseInt(v) : -1;
    }

    private Optional<GradeSettings> value() {
        return GradeSettings.parse(number(0), number(1), number(2));
    }

    private void step(int i, int delta) {
        if (i == 1) {
            if (number(i) == GradeSettings.FIVE_IN_32) {
                fields[i].setValue(delta > 0 ? "7" : "6");
                return;
            }
            if ((number(i) == 6 && delta > 0) || (number(i) == 7 && delta < 0)) {
                fields[i].setValue("5:32");
                return;
            }
        }
        int next = Math.clamp(number(i) + delta, MIN[i], MAX[i]);
        if (i == 1 && next > 0 && next < 3) {
            next = delta > 0 ? 3 : 0;
        }
        fields[i].setValue(Integer.toString(next));
    }

    private void validateFields() {
        if (apply == null) {
            return;
        }
        apply.active = value().isPresent() && player.holding();
        for (int i = 0; i < IDS.length; i++) {
            int n = number(i);
            boolean valid = i == 1 ? GradeSettings.validPreference(n) : n >= MIN[i];
            fields[i].setTextColor(valid ? 0xfff4e3 : 0xff7777);
        }
    }

    @Override
    protected void init() {
        x = (width - 304) / 2;
        y = (height - 174) / 2;
        apply = null;
        for (int i = 0; i < IDS.length; i++) {
            int row = i, top = y + 38 + 28 * i;
            EditBox box = fields[i] = addRenderableWidget(new EditBox(font, x + 218, top + 1, 48, 18, tr(IDS[i])));
            box.setMaxLength(i == 1 ? 4 : 3);
            box.setFilter(v -> v.matches("[0-9]{0,3}") || row == 1 && "5:32".startsWith(v));
            box.setValue(draft[i]);
            box.setTooltip(Tooltip.create(tr(IDS[i] + ".tip")));
            box.setResponder(s -> {
                draft[row] = s;
                validateFields();
            });
            for (int d : new int[] {-1, 1}) {
                addRenderableWidget(Button.builder(tr(d < 0 ? "decrease" : "increase"), b -> step(row, d))
                                .bounds(x + (d < 0 ? 192 : 272), top, 20, 20)
                                .build());
            }
        }
        addRenderableWidget(
                Button.builder(tr("reset"), b -> load(defaults)).bounds(x + 10, y + 144, 94, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                        .bounds(x + 109, y + 144, 87, 20)
                        .build());
        apply = addRenderableWidget(Button.builder(tr("apply"), b -> save()).bounds(x + 201, y + 144, 93, 20).build());
        validateFields();
    }

    private void save() {
        Optional<GradeSettings> settings = value();
        if (settings.isEmpty() || !player.holding()) {
            return;
        }
        PacketDistributor.sendToServer(new SettingsPayload(settings.get()));
        TrackPlacement.cached = null;
        onClose();
    }

    @Override
    public boolean keyPressed(int code, int scan, int mods) {
        if (code == GLFW.GLFW_KEY_ENTER || code == GLFW.GLFW_KEY_KP_ENTER) {
            save();
            return true;
        }
        return super.keyPressed(code, scan, mods);
    }

    @Override
    public void tick() {
        if (!player.holding()) {
            onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0, 0, width, height, 0x64050810);
        g.fill(x - 2, y - 2, x + 306, y + 176, 0xff121519);
        g.fill(x, y, x + 304, y + 174, 0xff252c32);
        g.fill(x, y, x + 304, y + 30, 0xff39434a);
        g.fill(x, y + 29, x + 304, y + 31, 0xffd5a252);
        g.renderItem(player.mainHandRail() ? minecraft.player.getMainHandItem() : minecraft.player.getOffhandItem(),
                x + 10, y + 6);
        g.drawString(font, title, x + 34, y + 10, 0xffffe1a1);
        for (int i = 0; i < IDS.length; i++) {
            int top = y + 38 + 28 * i;
            if (i % 2 == 0) {
                g.fill(x + 5, top - 5, x + 299, top + 23, 0xff2e363e);
            }
            g.drawString(font, tr(IDS[i]), x + 12, top, 0xfff4f4f4);
            g.drawString(font, tr(IDS[i] + ".range"), x + 12, top + 12, 0xffb3c9d4);
        }
        boolean ok = value().isPresent();
        Component message = ok && serverLimit > 0
                ? Component.translatable("tsulongtracks.settings.server_limit", serverLimit)
                : tr(ok ? "scope" : "invalid");
        g.drawCenteredString(font, message, width / 2, y + 125, ok ? 0xffa7e7c5 : 0xffff8888);
    }
}
