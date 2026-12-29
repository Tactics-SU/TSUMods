package dk.blueprint;

import net.minecraft.world.level.block.Block;

import java.util.ArrayDeque;
import java.util.BitSet;

/** A stroke, a preset or a material change is one undo step. Coordinates are X/Z indices. */
final class AreaDraft {
    enum Tool {
        BRUSH("areaOriginal"), AIR("areaAir"), ERASER("areaSkip"), RECTANGLE("rectangle"), FILL("fillTool"),
        OCCUPIED("occupiedTool");

        final String label;
        Tool(String label) { this.label = label; }
    }

    private record Edit(BitSet area, BitSet fill, BitSet air, Block material, BitSet occupied, Block lining, int layer, boolean single) {}
    private final ArrayDeque<Edit> history = new ArrayDeque<>();
    private final AreaMask grid;
    private BitSet mask, fill, air, occupied;
    private Block material, lining;
    private boolean single, erase, rectangle;
    private int layer, direction, span = 5, from = -1;
    private Tool tool = Tool.BRUSH;

    AreaDraft(AreaMask grid, BitSet outside, FillPlan plan, int initialLayer) {
        this(grid, outside, plan, new BitSet(), initialLayer);
    }

    AreaDraft(AreaMask grid, BitSet outside, FillPlan plan, BitSet clear, int initialLayer) {
        air = (BitSet) clear.clone();
        this.grid = grid;
        mask = (BitSet) outside.clone();
        fill = (BitSet) plan.cells().clone();
        material = plan.block();
        occupied = (BitSet) plan.occupied().clone();
        lining = plan.lining();
        layer = Math.clamp(initialLayer, 0, grid.height() - 1);
        detectShape();
    }

    int layer() { return layer; }
    boolean single() { return single; }
    int span() { return span; }
    int direction() { return direction; }
    Block material() { return material; }
    boolean occupied(int index) { return occupied.get(index); }
    Block lining() { return lining; }
    void lining(Block block) {
        if (block == lining) return;
        save();
        lining = block;
    }
    int included() { return grid.volume() - mask.cardinality(); }
    boolean hidden(int index) { return mask.get(index); }
    boolean placeholder(int index) { return fill.get(index); }
    boolean clears(int index) { return air.get(index); }
    BitSet air() { return (BitSet) air.clone(); }
    int steps() { return history.size(); }
    BitSet area() { return (BitSet) mask.clone(); }
    FillPlan plan() { return fill.isEmpty() ? FillPlan.NONE : new FillPlan((BitSet) fill.clone(), material, (BitSet) occupied.clone(), lining); }

    boolean allIncluded() {
        if (!single) return mask.isEmpty();
        int next = mask.nextSetBit(layer * grid.plane());
        return next < 0 || next >= (layer + 1) * grid.plane();
    }

    void material(Block block) {
        if (block == material) return;
        save();
        material = block;
    }

    void columns() {
        release();
        single = false;
        detectShape();
    }

    void setLayer(int y) {
        release();
        layer = Math.clamp(y, 0, grid.height() - 1);
        single = true;
        detectShape();
    }

    private AreaMask plane() { return new AreaMask(grid.width(), grid.depth(), 1); }

    private BitSet slice() {
        return mask.get(layer * grid.plane(), (layer + 1) * grid.plane());
    }

    private void detectShape() {
        int shape = single ? plane().diagonalShape(slice()) : grid.diagonalShape(mask);
        direction = Integer.signum(shape);
        if (direction != 0) span = Math.abs(shape);
    }

    private void save() {
        release();
        if (history.size() >= 32) history.removeFirst();
        history.addLast(new Edit((BitSet) mask.clone(), (BitSet) fill.clone(), (BitSet) air.clone(), material,
                (BitSet) occupied.clone(), lining, layer, single));
    }

    void undo() {
        if (!history.isEmpty()) {
            var edit = history.removeLast();
            layer = edit.layer();
            single = edit.single();
            air = edit.air();
            mask = edit.area();
            fill = edit.fill();
            material = edit.material();
            occupied = edit.occupied();
            lining = edit.lining();
        }
        detectShape();
        from = -1;
    }

    void preset(int sign) {
        save();
        direction = sign;
        if (!single) mask = sign == 0 ? new BitSet() : grid.diagonal(sign < 0, span);
        else {
            int base = layer * grid.plane();
            mask.clear(base, base + grid.plane());
            if (sign != 0) plane().diagonal(sign < 0, span).stream().forEach(i -> mask.set(base + i));
        }
    }

    void resize(int delta) {
        span = Math.clamp(span + delta, 1, 511);
        if (direction != 0) preset(direction);
    }

    void begin(int id, Tool selected, boolean rightClick) {
        begin(id, selected, rightClick, selected == Tool.RECTANGLE);
    }

    void begin(int id, Tool selected, boolean rightClick, boolean rectangular) {
        rectangle = rectangular;
        if (id < 0 || id >= grid.plane()) return;
        save();
        from = id;
        tool = selected;
        direction = 0;
        erase = rightClick || tool == Tool.ERASER;
        paint(id, id + 1);
    }

    private void paint(int start, int end) {
        for (int y = single ? layer : 0; y < (single ? layer + 1 : grid.height()); y++) {
            int a = start + y * grid.plane(), b = end + y * grid.plane();
            mask.set(a, b, erase);
            if (!erase) {
                fill.set(a, b, tool == Tool.FILL || tool == Tool.OCCUPIED);
                occupied.set(a, b, tool == Tool.OCCUPIED);
                air.set(a, b, tool == Tool.AIR);
            }
        }
    }

    void release() { from = -1; }

    void drag(int end) {
        if (from < 0 || end < 0 || end >= grid.plane()) return;
        int w = grid.width(), x0 = from % w, z0 = from / w, x1 = end % w, z1 = end / w;
        if (rectangle) {
            mask = (BitSet) history.getLast().area().clone();
            fill = (BitSet) history.getLast().fill().clone();
            occupied = (BitSet) history.getLast().occupied().clone();
            air = (BitSet) history.getLast().air().clone();
            for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++)
                paint(z * w + Math.min(x0, x1), z * w + Math.max(x0, x1) + 1);
        } else {
            int steps = Math.max(Math.abs(x1 - x0), Math.abs(z1 - z0));
            for (int i = 1; i <= steps; i++) {
                float t = (float) i / steps;
                int id = Math.round(x0 + t * (x1 - x0)) + w * Math.round(z0 + t * (z1 - z0));
                paint(id, id + 1);
            }
            from = end;
        }
    }

}
