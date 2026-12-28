package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.ArrayList;
import java.util.Set;

/** Согласует активную запись каталога, метки предмета и рабочую копию в BG2. */
final class GadgetStorage {

    private final ItemStack tool;
    private final BG2Data worldData;

    GadgetStorage(ItemStack tool, BG2Data worldData) {
        this.tool = tool;
        this.worldData = worldData;
    }

    static boolean validModel(CompoundTag data) {
        if (data == null || data.isEmpty() || data.sizeInBytes() > 1_500_000) return false;
        int states = data.getList("blockstatemap", Tag.TAG_COMPOUND).size();
        int[] cells = data.getIntArray("statelist");
        var a = BG2Data.readBlockPos(data, "startpos");
        var b = BG2Data.readBlockPos(data, "endpos");
        long count = 1;
        for (var axis : Direction.Axis.values()) {
            count *= 1 + Math.abs((long) a.get(axis) - b.get(axis));
            if (count > cells.length) return false;
        }
        if (count != cells.length) return false;
        var fill = FillPlan.read(data);
        if (fill == null || fill.cells().length() > count) return false;
        if (data.contains(AreaMask.AIR) && (!data.contains(AreaMask.AIR, Tag.TAG_BYTE_ARRAY)
                || data.getByteArray(AreaMask.AIR).length > AreaMask.MAX_BYTES || AreaMask.air(data).length() > count))
            return false;
        if (data.contains(AreaMask.KEY)) {
            var area = AreaMask.of(data);
            if (!data.contains(AreaMask.KEY, Tag.TAG_BYTE_ARRAY)
                    || AreaMask.read(data).length() > area.volume()) return false;
        }
        for (int index : cells) if (index < 0 || index >= states) return false;
        return true;
    }

    static String selected(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag()
                .getString("blueprint_active");
    }

    static boolean autoMe(ItemStack tool) {
        return tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getBoolean("blueprint_auto_me");
    }

    void setAutoMe(boolean enabled) {
        setAutoMe(tool, enabled);
    }

    static void setAutoMe(ItemStack tool, boolean enabled) {
        CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> {
            if (enabled) tag.putBoolean("blueprint_auto_me", true);
            else tag.remove("blueprint_auto_me");
        });
    }

    void clear() {
        CustomData.update(
                DataComponents.CUSTOM_DATA,
                tool,
                t -> {
                    t.remove("blueprint_active");
                    t.remove(MaterialFilter.Removal.KEY);
                    t.remove(AreaMask.AIR);
                    t.remove(AreaMask.KEY);
                    t.remove(AreaMask.LEGACY);
                    t.remove(FillPlan.KEY);
                    t.remove("blueprint_orientation");
                    t.remove("blueprint_pivot");
                    t.remove("blueprint_removed");
                    t.remove("blueprint_excluded");
                    t.remove("blueprint_skip_air");
                });
        GadgetNBT.clearCopyUUID(tool);
        GadgetNBT.setTemplateName(tool, "");
        worldData.getCopyPasteList(GadgetNBT.getUUID(tool), true);
    }

    void previewFilter(CompoundTag response, CompoundTag model) {
        var custom = tool.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        AreaMask.of(model).migrate(custom);
        if (custom.contains(FillPlan.KEY)) response.put(FillPlan.KEY, custom.getCompound(FillPlan.KEY));
        response.putInt(BlueprintTransform.KEY, custom.getInt("blueprint_orientation"));
        if (custom.contains(AreaMask.AIR)) response.putByteArray(AreaMask.AIR, custom.getByteArray(AreaMask.AIR));
        if (custom.contains(AreaMask.KEY)) response.putByteArray(AreaMask.KEY, custom.getByteArray(AreaMask.KEY));
        if (custom.contains("blueprint_pivot"))
            response.putInt(PasteOrigin.KEY, custom.getInt("blueprint_pivot"));
        if (custom.contains(MaterialFilter.Removal.KEY))
            response.putString(MaterialFilter.Removal.KEY, custom.getString(MaterialFilter.Removal.KEY));
        response.putIntArray("removed", custom.getIntArray("blueprint_removed"));
        response.put("excluded", custom.getList("blueprint_excluded", Tag.TAG_STRING));
    }

    void activate(CompoundTag row, ArrayList<StatePos> list) {
        activate(row, list, Set.of(), new int[0], PasteOrigin.UNCHANGED, 0);
    }

    void activate(CompoundTag row, ArrayList<StatePos> list, Set<String> excluded, int[] removed, int pivot,
            int orientation) {
        activate(row, list, excluded, removed, pivot, orientation, null, MaterialFilter.Removal.AUTO, null, null);
    }

    void activate(CompoundTag row, ArrayList<StatePos> list, Set<String> excluded, int[] removed, int pivot,
            int orientation, java.util.BitSet area, MaterialFilter.Removal rule, FillPlan fill, java.util.BitSet air) {
        write(tool, row, list, false);
        row.putLong("used", System.currentTimeMillis());
        CustomData.update(
                DataComponents.CUSTOM_DATA,
                tool,
                t -> {
                    t.putString("blueprint_active", row.getString("id"));
                    if (fill == null) t.remove(FillPlan.KEY);
                    else fill.write(t);
                    t.remove(AreaMask.LEGACY);
                    if (air == null) t.remove(AreaMask.AIR);
                    else t.putByteArray(AreaMask.AIR, air.toByteArray());
                    if (area == null) t.remove(AreaMask.KEY);
                    else t.putByteArray(AreaMask.KEY, area.toByteArray());
                    if (orientation == 0) t.remove("blueprint_orientation");
                    else t.putInt("blueprint_orientation", orientation);
                    if (pivot == PasteOrigin.UNCHANGED) t.remove("blueprint_pivot");
                    else t.putInt("blueprint_pivot", pivot);
                    if (removed.length == 0) t.remove("blueprint_removed");
                    else t.putIntArray("blueprint_removed", removed);
                    if (excluded.isEmpty()) t.remove("blueprint_excluded");
                    else t.put("blueprint_excluded", MaterialFilter.encode(excluded));
                    if (rule == MaterialFilter.Removal.AUTO) t.remove(MaterialFilter.Removal.KEY);
                    else t.putString(MaterialFilter.Removal.KEY, rule.name());
                    // Legacy variants collapsed skipped cells and natural air into one state.
                    if (row.getBoolean("skipAir"))
                        t.putBoolean("blueprint_skip_air", true);
                    else t.remove("blueprint_skip_air");
                });
    }

    void write(ItemStack stack, CompoundTag row, ArrayList<StatePos> list, boolean fresh) {
        // BG2 может поворачивать рабочую копию на месте. У шаблона и гаджета
        // должны быть разные объекты StatePos даже при общем источнике.
        var copy = new ArrayList<StatePos>(list.size());
        for (var pos : list) copy.add(DecorCell.duplicate(pos));
        worldData.addToCopyPaste(fresh ? GadgetNBT.setUUID(stack) : GadgetNBT.getUUID(stack), RailPlan.inherit(list, copy));
        GadgetNBT.setCopyUUID(stack);
        GadgetNBT.setTemplateName(stack, row.getString("name"));
    }
}
