package dk.blueprint;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import java.util.BitSet;
import java.util.UUID;
import java.util.function.IntConsumer;

/** Selection belongs to the folder import, independently of the model being previewed. */
final class FolderPanel {
    final UUID ticket;
    final ListTag rows;
    final BitSet selected = new BitSet();
    private final BitSet models = new BitSet();
    private final IntConsumer choose;
    int index = -1;
    private int scroll, maxScroll;

    FolderPanel(CompoundTag data, IntConsumer choose) {
        this.choose = choose;
        ticket = data.getUUID("ticket");
        rows = data.getList("bundle", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++)
            if (!rows.getCompound(i).getBoolean("folder")) models.set(i);
        selected.or(models);
    }

    void scroll(double dy) {
        scroll = Math.clamp(scroll - (int) (dy * 32), 0, maxScroll);
    }

    String title() {
        return rows.getCompound(Math.max(index, 0)).getString("name");
    }

    boolean canSave() {
        return models.isEmpty() || !selected.isEmpty();
    }

    String action() {
        return Component.translatable("bp.saveFolder", selected.cardinality(), models.cardinality()).getString();
    }

    void draw(UiFrame ui, GuiGraphics g, int left, int top, int right, int bottom, Runnable save) {
        boolean all = selected.equals(models);
        int width = right - left;
        ui.button(g, left + 3, top, width - 6, UiFrame.tr(all ? "uncheckAll" : "checkAll"), () -> {
            if (all) selected.clear();
            else selected.or(models);
        });
        if (canSave()) ui.button(g, left + 3, bottom - 18, width - 6, action(), save, true);
        top += 20;
        bottom -= 20;
        maxScroll = Math.max(0, rows.size() * 17 - bottom + top);
        scroll = Math.min(scroll, maxScroll);
        g.enableScissor(left, top, right, bottom);
        for (int i = 0; i < rows.size(); i++) {
            int y = top + i * 17 - scroll;
            if (y + 16 <= top || y >= bottom) continue;
            var row = rows.getCompound(i);
            int x = left + 3 + Math.min(width / 3, row.getInt("depth") * 7);
            String name = row.getString("name");
            boolean model = models.get(i);
            int id = i;
            int y1 = Math.max(y, top), h = Math.min(y + 16, bottom) - y1;
            var region = new UiFrame.Region(x, y1, right - x, h, () -> {
                if (ui.mouseX < x + 17) selected.flip(id);
                else choose.accept(id);
            }, () -> {});
            if (model) ui.regions.add(region);
            if (region.hit(ui.mouseX, ui.mouseY)) {
                ui.tip = name;
                g.fill(left + 2, y, right - 2, y + 16, 0xff365069);
            } else if (index == i) g.fill(left + 2, y, right - 2, y + 16, 0xff1d5876);
            if (model) {
                g.renderOutline(x + 2, y + 3, 10, 10, 0xff86b7d5);
                if (selected.get(i)) g.fill(x + 4, y + 5, x + 10, y + 11, 0xff61e7bb);
            }
            g.drawString(ui.font, ui.fit(model ? name : "▾ " + name, right - x - (model ? 20 : 4)),
                    x + (model ? 17 : 1), y + 4, model ? 0xfff0f7ff : 0xffffce7e);
        }
        g.disableScissor();
    }
}
