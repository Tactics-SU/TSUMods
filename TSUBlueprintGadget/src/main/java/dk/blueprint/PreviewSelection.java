package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Рабочая копия чертежа. Не зависит от экрана, камеры и клиентского рендера. */
final class PreviewSelection {
    record Material(String id, ItemStack stack, String label, int have, int need) {}

    private final LinkedHashSet<Integer> removed = new LinkedHashSet<>();
    private final Map<BlockPos, StatePos> pairs = new HashMap<>();
    private final Map<StatePos, Integer> indices = new IdentityHashMap<>();
    private final Map<String, Integer> reductions = new HashMap<>();
    private final List<StatePos> visibleCells = new ArrayList<>();
    private BlockPos pivot;
    private String isolate = "";
    private boolean restoring;
    private boolean creative;
    private final List<StatePos> omittedCells = new ArrayList<>();
    private final Set<String> excluded = new LinkedHashSet<>();
    private final Map<BlockState, MaterialFilter.Resource> resources = new HashMap<>();
    private final Map<StatePos, String> variantIds = new IdentityHashMap<>();

    private String materialId(StatePos cell) {
        String variant = variantIds.get(cell);
        return variant != null ? variant : resources.get(cell.state).id();
    }
    private final List<StatePos> original = new ArrayList<>();
    private final List<Material> materials = new ArrayList<>();
    private final List<StatePos> model = new ArrayList<>();
    private BlockPos min = BlockPos.ZERO, max = BlockPos.ZERO;
    private final Consumer<String> feedback;
    private long revision;
    private int waterSources;
    int waterMb() { return waterSources * 1000; }
    private RailPreview rails;
    private CompoundTag source;
    private BitSet outside = new BitSet(), savedArea = new BitSet();
    private AreaMask grid;
    private BitSet air = new BitSet(), savedAir = new BitSet();
    private final BitSet naturalAir = new BitSet(), voids = new BitSet(), skipped = new BitSet(), cleared = new BitSet();
    private final Map<Integer, Integer> partner = new HashMap<>();
    private boolean legacySkipAir;

    BitSet air() { return (BitSet) air.clone(); }
    boolean excavates(boolean replace) { return replace && !legacySkipAir; }

    enum Cell { SKIP, AIR, BLOCK, FILL, OCCUPIED }

    Cell result(int index, AreaDraft draft) {
        if (draft == null ? outside.get(index) : draft.hidden(index)) return Cell.SKIP;
        var mate = partner.isEmpty() ? null : partner.get(index);
        if (mate != null && (draft == null ? outside.get(mate) : draft.hidden(mate))) return Cell.SKIP;
        if (draft == null ? air.get(index) : draft.clears(index)) return Cell.AIR;
        if (mate != null && (draft == null ? air.get(mate) : draft.clears(mate))) return Cell.SKIP;
        boolean marker = draft == null ? fill.cells().get(index) : draft.placeholder(index);
        Cell type = (draft == null ? fill.occupied().get(index) : draft.occupied(index)) ? Cell.OCCUPIED : Cell.FILL;
        if (marker && !fill.cells().get(index)) return type;
        if (skipped.get(index)) return Cell.SKIP;
        if (cleared.get(index)) return Cell.AIR;
        if (marker) return type;
        if (voids.get(index)) return Cell.SKIP;
        return naturalAir.get(index) ? Cell.AIR : Cell.BLOCK;
    }

    String reason(int index, AreaDraft draft) {
        if (draft == null ? outside.get(index) : draft.hidden(index)) return "reasonArea";
        if (draft == null ? air.get(index) : draft.clears(index)) return "reasonAir";
        if (pointEdits.get(index)) return "reasonPoint";
        if (skipped.get(index) || cleared.get(index)) return "reasonType";
        return "";
    }

    private final BitSet pointEdits = new BitSet();

    void changeRule(MaterialFilter.Removal next) {
        rule = next;
        refreshModel();
    }
    private FillPlan fill = FillPlan.NONE, savedFill = FillPlan.NONE;
    private CompoundTag stockSnapshot = new CompoundTag();
    private BlueprintTransform orientation = BlueprintTransform.NONE;
    private final Set<String> cellMaterials = new LinkedHashSet<>();
    private final Map<String, Integer> curveReductions = new HashMap<>();
    private final Map<String, Integer> decorReductions = new HashMap<>();

    RailPreview rails() {
        return rails;
    }

    boolean editable(Material material) {
        return cellMaterials.contains(material.id()) || LootFrames.isFrame(material.id());
    }

    PreviewSelection(Consumer<String> feedback) {
        this.feedback = feedback;
    }

    MaterialFilter.Removal rule = MaterialFilter.Removal.AUTO;

    void clearModel() {
        rule = MaterialFilter.Removal.AUTO;
        source = null;
        fill = savedFill = FillPlan.NONE;
        outside = new BitSet();
        savedArea = new BitSet();
        air = savedAir = new BitSet();
        legacySkipAir = false;
        voids.clear();
        naturalAir.clear();
        partner.clear();
        orientation = BlueprintTransform.NONE;
        pivot = null;
        isolate = "";
        revision++;
        restoring = false;
        omittedCells.clear();
        removed.clear();
        indices.clear();
        pairs.clear();
        reductions.clear();
        decorReductions.clear();
        visibleCells.clear();
        original.clear();
        model.clear();
        materials.clear();
        resources.clear();
        variantIds.clear();
        rails = null;
        cellMaterials.clear();
        curveReductions.clear();
        excluded.clear();
        pointEdits.clear();
        skipped.clear();
        cleared.clear();
    }

    void load(CompoundTag data, Player player, boolean restoreFilter) {
        var transform = restoreFilter ? new BlueprintTransform(data.getInt(BlueprintTransform.KEY))
                : BlueprintTransform.NONE;
        var tag = data.getCompound("data");
        var base = FillPlan.read(tag).transform(AreaMask.of(tag), transform);
        var chosen = restoreFilter && data.contains(FillPlan.KEY) ? FillPlan.read(data) : base;
        loadCells(chosen.apply(transform.apply(BG2Data.statePosListFromNBTMapArray(tag))), data, player, restoreFilter);
        fill = chosen;
        savedFill = base;
        stockSnapshot = data.getCompound("stock").copy();
        source = tag;
        orientation = transform;
        savedArea = AreaMask.of(tag).transform(AreaMask.read(tag), transform);
        outside = restoreFilter && data.contains(AreaMask.KEY) ? AreaMask.read(data) : savedArea;
        legacySkipAir = data.getBoolean("legacySkipAir");
        savedAir = AreaMask.of(tag).transform(AreaMask.air(tag), transform);
        air = restoreFilter && data.contains(AreaMask.AIR) ? AreaMask.air(data) : savedAir;
        if (!outside.isEmpty() || !air.isEmpty()) refreshModel();
    }

    boolean transformed() {
        return orientation.code() != 0;
    }

    void transform(BlueprintTransform step, Player player) {
        if (source == null || !loaded()) return;
        var next = new CompoundTag();
        next.put("data", source);
        var stock = stockSnapshot.copy();
        for (var item : materials) stock.putInt(item.id(), item.have());
        next.put("stock", stock);
        writeFilter(next);
        next.putBoolean("legacySkipAir", legacySkipAir);
        next.putInt(BlueprintTransform.KEY, orientation.then(step).code());
        if (next.contains(FillPlan.KEY)) fill.transform(grid, step).write(next);
        if (next.contains(AreaMask.AIR)) next.putByteArray(AreaMask.AIR, grid.transform(air, step).toByteArray());
        if (next.contains(AreaMask.KEY))
            next.putByteArray(AreaMask.KEY, grid.transform(outside, step).toByteArray());
        var extent = max.subtract(min);
        if (pivot != null) next.putInt(PasteOrigin.KEY, step.index(next.getInt(PasteOrigin.KEY), extent));
        if (!removed.isEmpty()) next.putIntArray("removed",
                removed.stream().mapToInt(i -> step.index(i, extent)).toArray());
        String focus = isolate;
        boolean showOmitted = restoring;
        load(next, player, true);
        if (!focus.isEmpty()) focusMaterial(focus, showOmitted);
    }

    void loadCells(ArrayList<StatePos> cells, CompoundTag data, Player player, boolean restoreFilter) {
        clearModel();
        if (cells.isEmpty()) return;
        creative = player.isCreative();
        min = cells.getFirst().pos;
        max = cells.getLast().pos;
        // Автодобор МЭ передаёт только ещё не поставленные блоки в порядке очереди.
        // В таком списке первая и последняя позиции не задают углы объёма.
        if (!data.contains("data")) {
            for (var c : cells) {
                min = BlockPos.min(min, c.pos);
                max = BlockPos.max(max, c.pos);
            }
        }
        grid = AreaMask.of(min, max);
        var counts = new LinkedHashMap<String, Integer>();
        var first = new HashMap<String, BlockState>();
        var variants = new HashMap<String, ItemStack>();
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            if (cell.state.isAir() || LootCell.skip(cell, player)) {
                if (cell.state.is(net.minecraft.world.level.block.Blocks.VOID_AIR) || !cell.state.isAir())
                    voids.set(grid.index(cell.pos, min));
                else naturalAir.set(grid.index(cell.pos, min));
                continue;
            }
            // Индекс относится к плотному массиву BG2, включая воздух. Порядок
            // видимых блоков меняется при фильтрации и для отправки не подходит.
            indices.put(cell, i);
            if (PairedBlocks.supported(cell.state)) pairs.put(cell.pos, cell);
            original.add(cell);
            if (cell instanceof DecorCell d && !d.parts.isEmpty()) {
                var stack = DomumDecor.stack(d);
                var id = DomumDecor.id(stack);
                variants.putIfAbsent(id, stack);
                variantIds.put(cell, id);
                counts.merge(id, MaterialFilter.units(cell.state), Integer::sum);
                continue;
            }
            var resource =
                    resources.computeIfAbsent(cell.state, s -> MaterialFilter.resource(s, player));
            counts.merge(resource.id(), MaterialFilter.units(cell.state), Integer::sum);
            first.putIfAbsent(resource.id(), cell.state);
        }
        // Один щелчок, одна запись отмены и один предмет на обе половины.
        for (var part : pairs.values()) {
            if (!PairedBlocks.secondary(part.state)) continue;
            var primary = pairs.get(PairedBlocks.other(part));
            if (primary != null && primary.state == PairedBlocks.mate(part.state)) {
                indices.put(part, indices.get(primary));
                int a = grid.index(primary.pos, min), b = grid.index(part.pos, min);
                partner.put(a, b);
                partner.put(b, a);
            }
        }
        cellMaterials.addAll(counts.keySet());
        // Покрытия следуют за каркасом. Они могут совпадать с материалами обычных блоков.
        for (var cell : original) {
            if (cell instanceof DecorCell decor) {
                decor.signItems(item -> {
                    var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString();
                    variants.putIfAbsent(id, new ItemStack(item));
                    counts.merge(id, 1, Integer::sum);
                });
                decor.materials(state -> {
                    var r = resources.computeIfAbsent(state, s -> MaterialFilter.resource(s, player));
                    counts.merge(r.id(), 1, Integer::sum);
                    first.putIfAbsent(r.id(), state);
                });
            }
        }
        if (cells instanceof RailPlan plan && !RailPlan.blocked(plan)) {
            rails = new RailPreview(plan);
            rails.costs((state, amount) -> {
                var resource = resources.computeIfAbsent(state, s -> MaterialFilter.resource(s, player));
                counts.merge(resource.id(), amount, Integer::sum);
                first.putIfAbsent(resource.id(), state);
            });
        }
        var stock = data.getCompound("stock");
        var frames = new LinkedHashMap<String, Integer>();
        for (var cell : original)
            if (cell instanceof LootCell l)
                l.frameCosts(creative, (key, n) -> frames.merge(key, n, Integer::sum));
        frames.forEach((key, count) -> {
            var stack = new ItemStack(key.equals(LootFrames.PLAIN)
                    ? net.minecraft.world.item.Items.ITEM_FRAME : net.minecraft.world.item.Items.GLOW_ITEM_FRAME);
            materials.add(new Material(key, stack, stack.getHoverName().getString(), stock.getInt(key), count));
        });
        counts.forEach(
                (id, need) -> {
                    var state = first.get(id);
                    var stack = variants.containsKey(id) ? variants.get(id) : resources.get(state).stack();
                    String label =
                            stack.isEmpty()
                                    ? state.getBlock().getName().getString()
                                    : stack.getHoverName().getString();
                    if (variants.containsKey(id) && DecorCell.domumItem(stack)) {
                        String type = DomumDecor.panelType(stack);
                        if (!type.isEmpty()) label += " · " + type;
                    }
                    materials.add(new Material(id, stack, label, stock.getInt(id), need));
                });
        materials.sort(Comparator.comparingInt(Material::need).reversed());
        if (restoreFilter) {
            rule = java.util.Objects.requireNonNullElse(MaterialFilter.Removal.read(data), MaterialFilter.Removal.AUTO);
            if (data.contains(PasteOrigin.KEY)) {
                int index = data.getInt(PasteOrigin.KEY);
                if (index >= 0 && index < cells.size())
                    setGridPivot(cells.get(index).pos);
            }
            for (int i : data.getIntArray("removed"))
                if (i >= 0 && i < cells.size() && indices.containsKey(cells.get(i))) removed.add(indices.get(cells.get(i)));
            excluded.addAll(MaterialFilter.read(data));
            excluded.removeIf(id -> !cellMaterials.contains(id) && !frames.containsKey(id));
            if (excluded.containsAll(cellMaterials)) excluded.removeAll(cellMaterials);
        }
        refreshModel();
    }

    BlockPos pivot() {
        return pivot == null ? BlockPos.ZERO : pivot;
    }

    boolean movedPivot() {
        return pivot != null;
    }

    void setPivot(StatePos cell) {
        if (cell != null && !indices.containsKey(cell)) return;
        setGridPivot(cell == null ? BlockPos.ZERO : cell.pos);
    }

    void setGridPivot(BlockPos pos) {
        if (pos.equals(BlockPos.ZERO)) pivot = null;
        else if (pos.getX() >= min.getX() && pos.getX() <= max.getX()
                && pos.getY() >= min.getY() && pos.getY() <= max.getY()
                && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ())
            pivot = pos.immutable();
    }

    boolean edited() {
        return !air.equals(savedAir) || transformed() || movedPivot() || filtered() || !outside.equals(savedArea) || !fill.equals(savedFill);
    }

    AreaMask grid() { return grid; }

    BitSet area() { return (BitSet) outside.clone(); }

    FillPlan fill() { return fill; }

    boolean applyArea(BitSet mask, FillPlan plan, Player player) {
        return applyArea(mask, plan, air, player);
    }

    boolean applyArea(BitSet mask, FillPlan plan, BitSet clear, Player player) {
        if (plan.equals(fill)) {
            var previous = air;
            air = (BitSet) clear.clone();
            if (applyArea(mask)) return true;
            air = previous;
            refreshModel();
            return false;
        }
        var next = new CompoundTag();
        next.put("data", source);
        next.put("stock", stockSnapshot.copy());
        writeFilter(next);
        next.putBoolean("legacySkipAir", legacySkipAir);
        next.putByteArray(AreaMask.KEY, mask.toByteArray());
        next.putByteArray(AreaMask.AIR, clear.toByteArray());
        plan.write(next);
        for (var block : plan.materials()) {
            var item = block.asItem();
            var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString();
            if (!stockSnapshot.contains(id)) next.getCompound("stock").putInt(id, player.getInventory().countItem(item));
        }
        var trial = new PreviewSelection(ignored -> {});
        trial.load(next, player, true);
        if (trial.empty()) return false;
        load(next, player, true);
        return true;
    }

    List<StatePos> columns(Player player) {
        if (fill.cells().isEmpty() || source == null) return Collections.unmodifiableList(original);
        // Painting over a saved placeholder with the brush reveals the underlying model.
        var cells = orientation.apply(BG2Data.statePosListFromNBTMapArray(source));
        return cells.stream().filter(c -> !c.state.isAir() && !LootCell.skip(c, player)).toList();
    }

    boolean applyArea(BitSet mask) {
        var old = outside;
        outside = (BitSet) mask.clone();
        refreshModel();
        if (!empty()) return true;
        outside = old;
        refreshModel();
        return false;
    }

    void updateStock(CompoundTag stock) {
        stockSnapshot = stock.copy();
        materials.replaceAll(item -> new Material(item.id, item.stack, item.label,
                stock.getInt(item.id), item.need));
    }

    boolean filtered() {
        return !removed.isEmpty() || !excluded.isEmpty();
    }

    int need(Material item) {
        if (LootFrames.isFrame(item.id) && excluded.contains(item.id)) return 0;
        return item.need - reductions.getOrDefault(item.id, 0)
                - curveReductions.getOrDefault(item.id, 0)
                - decorReductions.getOrDefault(item.id, 0);
    }

    void focusMaterial(String id, boolean showOmitted) {

        isolate = id;
        restoring = showOmitted;
        refreshModel();
    }

    // Смета и постройка используют всю рабочую копию. Изоляция материала
    // меняет лишь видимые ячейки, даже когда показываем исключённые блоки.
    private void refreshModel() {
        revision++;
        model.clear();
        visibleCells.clear();
        omittedCells.clear();
        reductions.clear();
        decorReductions.clear();
        pointEdits.clear();
        skipped.clear();
        cleared.clear();
        waterSources = 0;
        for (var cell : original) {
            var id = materialId(cell);
            int index = grid.index(cell.pos, min);
            boolean hidden = false;
            if (!outside.isEmpty() || !air.isEmpty()) {
                hidden = outside.get(index) || air.get(index);
                var mate = partner.get(index);
                if (mate != null) hidden |= outside.get(mate) || air.get(mate);
            }
            boolean point = removed.contains(indices.get(cell));
            if (point) pointEdits.set(index);
            if (point && !PairedBlocks.secondary(cell.state)) reductions.merge(id, 1, Integer::sum);
            if (point || excluded.contains(id)) {
                if (rule.replacement(cell.state).is(net.minecraft.world.level.block.Blocks.VOID_AIR)) skipped.set(index);
                else cleared.set(index);
            }
            if (hidden || point || excluded.contains(id)) {
                int extra = MaterialFilter.units(cell.state) - (point ? 1 : 0);
                if (extra > 0) decorReductions.merge(id, extra, Integer::sum);
                if (cell instanceof DecorCell decor) {
                    decor.signItems(item -> decorReductions.merge(
                            net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString(), 1, Integer::sum));
                    decor.materials(state ->
                            decorReductions.merge(resources.get(state).id(), 1, Integer::sum));
                }
                if (cell instanceof LootCell l)
                    l.frameCosts(creative, (key, n) -> decorReductions.merge(key, n, Integer::sum));
                if (!hidden && isolate.equals(id)) omittedCells.add(cell);
            } else {
                if (cell.state.is(net.minecraft.world.level.block.Blocks.WATER)
                        && cell.state.getFluidState().isSource()) waterSources++;
                model.add(cell);
                if (isolate.isEmpty() || isolate.equals(id)) visibleCells.add(cell);
            }
        }
        if (omittedCells.isEmpty()) restoring = false;
        if (visibleCells.isEmpty() && !isolate.isEmpty()) {
            if (omittedCells.isEmpty()) {
                isolate = "";
                visibleCells.addAll(model);
            } else restoring = true;
        }
        if (restoring) {
            visibleCells.clear();
            visibleCells.addAll(omittedCells);
        }
        curveReductions.clear();
        if (rails != null)
            rails.update(model, visibleCells, (state, count) ->
                    curveReductions.merge(resources.get(state).id(), count, Integer::sum));
    }

    void restoreCell(StatePos target) {
        if (!omittedCells.contains(target)) return;
        // При возврате одной ячейки из отключённого типа переводим остальные в точечные исключения.
        if (excluded.contains(isolate)) {
            int remaining =
                    removed.size() - reductions.getOrDefault(isolate, 0) + omittedCells.size() - 1;
            if (remaining > MaterialFilter.LIMIT) {
                feedback.accept("pointLimit");
                return;
            }
            excluded.remove(isolate);
            for (var cell : omittedCells) if (cell != target) removed.add(indices.get(cell));
        }
        removed.remove(indices.get(target));
        feedback.accept("");
        refreshModel();
    }

    void toggle(Material material) {
        if (need(material) == 0) {
            for (var cell : original)
                if (material.id.equals(materialId(cell)))
                    removed.remove(indices.get(cell));
            excluded.remove(material.id);
        } else if (!excluded.remove(material.id)) {
            if (model.stream().allMatch(cell -> materialId(cell).equals(material.id))) {
                feedback.accept("emptyFilter");
                return;
            }
            if (excluded.size() >= MaterialFilter.LIMIT) {
                feedback.accept("filterLimit");
                return;
            }
            excluded.add(material.id);
        }
        feedback.accept("");
        refreshModel();
    }

    void omit(StatePos cell) {
        if (model.size() <= (PairedBlocks.supported(cell.state) ? 2 : 1)) {
            feedback.accept("emptyFilter");
            return;
        }
        if (removed.size() >= MaterialFilter.LIMIT) {
            feedback.accept("pointLimit");
            return;
        }
        removed.add(indices.get(cell));
        refreshModel();
    }

    long revision() {
        return revision;
    }

    boolean empty() {
        return model.isEmpty();
    }

    boolean loaded() {
        return !original.isEmpty();
    }

    int size() {
        return model.size();
    }

    int originalSize() {
        return original.size();
    }

    BlockPos min() {
        return min;
    }

    BlockPos max() {
        return max;
    }

    String focus() {
        return isolate;
    }

    boolean restoring() {
        return restoring;
    }

    int omittedCount() {
        return omittedCells.size();
    }

    int filterCount() {
        return removed.size() + excluded.size();
    }

    List<StatePos> visible() {
        return Collections.unmodifiableList(visibleCells);
    }

    List<Material> materials() {
        return Collections.unmodifiableList(materials);
    }

    int deficit(Material item) {
        if (item.stack().isEmpty() || disabled(item)) return 0;
        return Math.max(0, need(item) - item.have());
    }

    boolean disabled(Material item) {
        return excluded.contains(item.id) || need(item) == 0;
    }

    boolean canSwitch() {
        return !omittedCells.isEmpty()
                && !excluded.contains(isolate)
                && materials.stream().anyMatch(item -> isolate.equals(item.id) && need(item) > 0);
    }

    void restoreAll() {
        removed.clear();
        excluded.clear();
        focusMaterial("", false);
    }

    boolean undo() {
        if (removed.isEmpty()) return false;
        removed.removeLast();
        refreshModel();
        return true;
    }

    void writeFilter(CompoundTag req) {
        if (filtered()) req.putString(MaterialFilter.Removal.KEY, rule.name());
        if (!fill.equals(savedFill)) fill.write(req);
        if (!air.equals(savedAir)) req.putByteArray(AreaMask.AIR, air.toByteArray());
        if (!outside.equals(savedArea)) req.putByteArray(AreaMask.KEY, outside.toByteArray());
        if (transformed()) req.putInt(BlueprintTransform.KEY, orientation.code());
        if (pivot != null) {
            // Порядок BlockPos.betweenClosed у BG2: сначала X, затем Y, затем Z.
            var p = pivot.subtract(min);
            var extent = max.subtract(min);
            req.putInt(PasteOrigin.KEY, p.getX() + (extent.getX() + 1)
                    * (p.getY() + (extent.getY() + 1) * p.getZ()));
        }
        if (!excluded.isEmpty()) req.put("excluded", MaterialFilter.encode(excluded));
        if (!removed.isEmpty())
            req.putIntArray("removed", removed.stream().mapToInt(Integer::intValue).toArray());
    }
}
