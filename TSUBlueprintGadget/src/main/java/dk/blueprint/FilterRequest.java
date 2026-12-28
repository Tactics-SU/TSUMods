package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;

/** Проверенный размер фильтра. Координаты и принадлежность материалов проверяет MaterialFilter. */
record FilterRequest(Set<String> excluded, int[] removed, int pivot, BlueprintTransform transform,
                     java.util.BitSet area, FillPlan fill, MaterialFilter.Removal rule, java.util.BitSet air) {
    private static final Set<String> CATALOG_OPERATIONS =
            Set.of("select", "export", "share", "variant", "overwrite");
    private static final Set<String> IMPORT_OPERATIONS =
            Set.of("load", "loadAs", "replace", "duplicate");

    static boolean usesCatalogModel(String operation) {
        return CATALOG_OPERATIONS.contains(operation);
    }

    static boolean supports(String operation) {
        return usesCatalogModel(operation) || IMPORT_OPERATIONS.contains(operation);
    }

    static FilterRequest read(CompoundTag request) {
        Set<String> excluded = MaterialFilter.read(request);
        int[] removed = request.getIntArray("removed");
        if (removed.length > MaterialFilter.LIMIT
                || (request.contains("removed") && removed.length == 0)) return null;
        if (excluded.size() > MaterialFilter.LIMIT
                || (request.contains("excluded") && excluded.isEmpty())) return null;

        int pivot = PasteOrigin.UNCHANGED;
        if (request.contains(PasteOrigin.KEY)) {
            if (!request.contains(PasteOrigin.KEY, net.minecraft.nbt.Tag.TAG_INT)) return null;
            pivot = request.getInt(PasteOrigin.KEY);
            if (pivot < 0) return null;
        }
        int orientation = request.getInt(BlueprintTransform.KEY);
        if (orientation < 0 || orientation > 7) return null;
        if (request.contains(AreaMask.KEY) && (!request.contains(AreaMask.KEY, net.minecraft.nbt.Tag.TAG_BYTE_ARRAY)
                || request.getByteArray(AreaMask.KEY).length > AreaMask.MAX_BYTES)) return null;
        if (request.contains(AreaMask.AIR) && (!request.contains(AreaMask.AIR, net.minecraft.nbt.Tag.TAG_BYTE_ARRAY)
                || request.getByteArray(AreaMask.AIR).length > AreaMask.MAX_BYTES)) return null;
        var fill = FillPlan.read(request);
        var rule = MaterialFilter.Removal.read(request);
        if (fill == null || rule == null) return null;
        return new FilterRequest(excluded, removed, pivot, new BlueprintTransform(orientation),
                request.contains(AreaMask.KEY) ? AreaMask.read(request) : null,
                request.contains(FillPlan.KEY) ? fill : null, rule, request.contains(AreaMask.AIR) ? AreaMask.air(request) : null);
    }

    boolean empty() {
        return air == null && area == null && fill == null && excluded.isEmpty() && removed.length == 0 && pivot == PasteOrigin.UNCHANGED && transform.code() == 0;
    }

    boolean filtersBlocks() {
        return removed.length != 0 || excluded.stream().anyMatch(id -> !LootFrames.isFrame(id));
    }

    CompoundTag apply(ServerPlayer player, CompoundTag data) {
        // Индексы привязки и исключений относятся к уже повёрнутой сетке.
        var moved = PasteOrigin.move(transform.apply(data), pivot);
        if (moved == null) return null;
        var mask = area != null ? area : AreaMask.of(data).transform(AreaMask.read(data), transform);
        var plan = fill != null ? fill : FillPlan.read(data).transform(AreaMask.of(data), transform);
        if (plan.cells().length() > moved.getIntArray("statelist").length
                || !plan.cells().isEmpty() && !plan.allowed(player.level())) return null;
        if (moved.contains(FillPlan.KEY) || !plan.cells().isEmpty()) {
            moved = moved.copy();
            moved.remove(FillPlan.KEY);
            if (!plan.cells().isEmpty()) {
                if (!filtersBlocks()) plan.write(moved);
                else {
                    var list = plan.apply(BG2Data.statePosListFromNBTMapArray(moved));
                    moved = BG2Data.statePosListToNBTMapArray(list);
                }
            }
        }
        var clear = air != null ? air : AreaMask.of(data).transform(AreaMask.air(data), transform);
        var result = AreaMask.attach(MaterialFilter.apply(player, moved, excluded, removed, rule), mask, clear);
        if (result != null && result.contains(FillCell.KEY)) FillPlan.importMarkers(result);
        return result != null && GadgetStorage.validModel(result) ? result : null;
    }
}
