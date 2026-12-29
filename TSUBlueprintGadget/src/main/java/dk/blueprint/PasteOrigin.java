package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;

/** Позиция вставки BG2 всегда (0,0,0). Переносим систему координат модели,
 * не изменяя смещение игрока, порядок ячеек и локальные векторы кривых. */
final class PasteOrigin {
    static final int UNCHANGED = -1;
    static final String KEY = "pivot";

    static CompoundTag move(CompoundTag model, int index) {
        if (model == null || index == UNCHANGED) return model;
        if (index < 0 || index >= model.getIntArray("statelist").length) return null;
        var cells = BG2Data.statePosListFromNBTMapArray(model);
        if (index >= cells.size() || RailPlan.blocked(cells)) return null;
        var origin = cells.get(index).pos;
        if (origin.equals(BlockPos.ZERO)) return model;

        // Сохраняем исходную палитру. Для обычных моделей достаточно двух границ.
        var result = model.copy();
        result.put("startpos", BG2Data.writeBlockPos(cells.getFirst().pos.subtract(origin)));
        result.put("endpos", BG2Data.writeBlockPos(cells.getLast().pos.subtract(origin)));
        if (model.contains(DecorData.KEY)) {
            var moved = new ArrayList<StatePos>();
            for (var cell : cells) {
                if (cell instanceof DecorCell d) {
                    var base = new StatePos(d.state, d.pos.subtract(origin));
                    moved.add(d.at(base));
                }
            }
            result.remove(DecorData.KEY);
            DecorData.save(moved, result);
        }
        if (cells instanceof RailPlan plan) {
            var arcs = plan.arcs.stream().map(arc -> new RailPlan.Arc(
                    shift(arc.a(), origin), shift(arc.b(), origin), arc.material(),
                    arc.girder(), arc.smoothA(), arc.smoothB(), arc.grade())).toList();
            RailPlan.save(new RailPlan(new ArrayList<>(), arcs), result);
        }
        return result;
    }

    private static RailPlan.End shift(RailPlan.End end, BlockPos origin) {
        return new RailPlan.End(end.pos().subtract(origin), end.offset(), end.axis(), end.normal());
    }
}
