package su.tactics.tsucolonyzone;

import java.util.Arrays;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

final class ZoneScreen extends Screen {
    private static final String[] AXES = {"north", "east", "west", "south", "up", "down"};
    // Visual and tab order only; fields and payloads stay indexed by AXES.
    private static final int[] DISPLAY_ORDER = {0, 3, 2, 1, 4, 5};
    private static final int[] OPPOSITE = {3, 2, 1, 0, 5, 4};
    private static final String[] PAIR_ERRORS = {"invalid_ns", "invalid_we", "invalid_we", "invalid_ns", "invalid_du", "invalid_du"};
    private static final int TEXT_LIMIT = 32, INVALID = Zone.MAX_OFFSET + 1;
    final ResourceLocation dimension;
    private Zone zone;
    private final Button[] decrease = new Button[AXES.length];
    private final Button[] increase = new Button[AXES.length];
    private final EditBox[] fields = new EditBox[AXES.length];
    private Button apply, preview, reset;
    private Component status;
    private boolean error, pending, rejected;
    private int[] submitted;

    ZoneScreen(ResourceLocation dimension, Zone zone) {
        super(text("title"));
        this.dimension = dimension;
        this.zone = zone;
    }
    private static Component text(String key) { return Component.translatable("screen.tsucolonyzone." + key); }
    Zone zone() { return zone; }
    void update(Zone value) {
        boolean hadDraft = fields[0] != null && !Arrays.equals(readDraft(), zone.offsets());
        int[] offsets = value.offsets();
        rejected = submitted != null && !Arrays.equals(submitted, offsets);
        zone = value;
        if (fields[0] != null && (!hadDraft || (submitted != null && !rejected))) {
            for (int i = 0; i < fields.length; i++) fields[i].setValue(Integer.toString(offsets[i]));
        }
        pending = false;
        submitted = null;
        refresh();
    }
    private void send(CustomPacketPayload payload) {
        pending = true;
        rejected = false;
        refresh();
        PacketDistributor.sendToServer(payload);
    }
    private void step(int axis, int delta) {
        int[] draft = readDraft();
        if (pending || !canStep(draft, axis, delta, !Arrays.equals(draft, zone.offsets()))) return;
        if (Arrays.equals(draft, zone.offsets())) send(new ZoneNet.Edit(dimension, zone.anchor(), axis, delta));
        else fields[axis].setValue(Integer.toString(draft[axis] + delta));
    }
    private void applyDraft() {
        int[] d = readDraft();
        if (pending || !valid(d) || Arrays.equals(d, zone.offsets())) return;
        submitted = d;
        send(new ZoneNet.SetOffsets(dimension, zone.anchor(), d[0], d[1], d[2], d[3], d[4], d[5]));
    }
    private void resetRoutes() {
        if (pending || !Arrays.equals(readDraft(), zone.offsets())) return;
        PacketDistributor.sendToServer(new ZoneNet.ResetRoutes(dimension, zone.anchor()));
    }
    @Override protected void init() {
        int x = width / 2, y = height / 2 - 82;
        int[] current = zone.offsets();
        for (int row = 0; row < DISPLAY_ORDER.length; row++) {
            int axis = DISPLAY_ORDER[row], yy = y + row * 19;
            String value = fields[axis] == null ? Integer.toString(current[axis]) : fields[axis].getValue();
            decrease[axis] = addRenderableWidget(Button.builder(Component.literal("−"), b -> step(axis, -1)).bounds(x - 104, yy, 24, 18).build());
            EditBox field = new EditBox(font, x + 24, yy, 50, 18, text(AXES[axis]));
            field.setMaxLength(TEXT_LIMIT);
            field.setValue(value);
            field.setResponder(input -> { rejected = false; refresh(); });
            fields[axis] = addRenderableWidget(field);
            increase[axis] = addRenderableWidget(Button.builder(Component.literal("+"), b -> step(axis, 1)).bounds(x + 80, yy, 24, 18).build());
        }
        apply = addRenderableWidget(Button.builder(text("apply"), b -> applyDraft()).bounds(x - 104, y + 118, 72, 18).build());
        preview = addRenderableWidget(Button.builder(Component.empty(), b -> send(new ZoneNet.Edit(dimension, zone.anchor(), 6, 0)))
            .bounds(x - 28, y + 118, 132, 18).build());
        reset = addRenderableWidget(Button.builder(text("reset_routes"), b -> resetRoutes())
            .bounds(x - 104, y + 139, 208, 18).tooltip(Tooltip.create(text("reset_routes_hint"))).build());
        refresh();
    }
    private static int parse(String value) {
        // EditBox truncates long pastes at its limit. Do not treat truncated input as a value.
        if (value.length() >= TEXT_LIMIT) return INVALID;
        try {
            int offset = Integer.parseInt(value.strip().replace('−', '-'));
            return Zone.inRange(offset) ? offset : INVALID;
        } catch (NumberFormatException e) {
            return INVALID;
        }
    }
    private int[] readDraft() {
        int[] draft = new int[fields.length];
        for (int i = 0; i < draft.length; i++) draft[i] = parse(fields[i].getValue());
        return draft;
    }
    private static boolean valid(int[] d) { return Zone.validOffsets(d[0], d[1], d[2], d[3], d[4], d[5]); }
    private static boolean canStep(int[] d, int i, int delta, boolean dirty) {
        return d[i] != INVALID && Zone.inRange(d[i] + delta) && (dirty || d[i] + delta + d[OPPOSITE[i]] >= 0);
    }
    private void refresh() {
        if (preview == null) return;
        int[] draft = readDraft();
        boolean dirty = !Arrays.equals(draft, zone.offsets());
        boolean badNumber = false;
        String badPair = null;
        for (int i = 0; i < draft.length; i++) {
            int opposite = draft[OPPOSITE[i]];
            boolean pairInvalid = draft[i] != INVALID && opposite != INVALID && draft[i] + opposite < 0;
            if (pairInvalid && badPair == null) badPair = PAIR_ERRORS[i];
            badNumber |= draft[i] == INVALID;
            fields[i].setTextColor(draft[i] == INVALID || pairInvalid ? 0xFF6666 : 0xE0E0E0);
            fields[i].setEditable(!pending);
            decrease[i].active = !pending && canStep(draft, i, -1, dirty);
            increase[i].active = !pending && canStep(draft, i, 1, dirty);
        }
        apply.active = !pending && dirty && valid(draft);
        preview.active = !pending;
        reset.active = !pending && !dirty;
        preview.setMessage(text(zone.preview() ? "preview_on" : "preview_off"));
        error = badNumber || badPair != null || rejected;
        status = text(badNumber ? "invalid_offset" : badPair != null ? badPair : rejected ? "rejected" : pending ? "pending" : "offset_hint");
    }
    @Override public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        int x = width / 2, y = height / 2 - 82;
        g.drawCenteredString(font, title, x, y - 15, 0xFFFFFF);
        for (int row = 0; row < DISPLAY_ORDER.length; row++) {
            g.drawString(font, text(AXES[DISPLAY_ORDER[row]]), x - 74, y + row * 19 + 5, 0xFFFFFF);
        }
        g.drawCenteredString(font, status, x, y + 162, error ? 0xFF6666 : 0xE0E0E0);
    }
    @Override public boolean isPauseScreen() { return false; }
}
