package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class SelectionTests {
    @GameTest(template = "empty")
    public static void selectiveRestore(GameTestHelper h) {
        var player = BlueprintTests.survival(h, "Selection");
        var cells = new ArrayList<StatePos>();
        // Воздух отличает индекс плотной модели от номера в списке видимых блоков.
        for (var block :
                List.of(Blocks.AIR, Blocks.TORCH, Blocks.STONE, Blocks.AIR, Blocks.TORCH)) {
            cells.add(new StatePos(block.defaultBlockState(), new BlockPos(cells.size(), 0, 0)));
        }
        var preview = new CompoundTag();
        var original = BG2Data.statePosListToNBTMapArray(cells);
        preview.put("data", original);
        var errors = new ArrayList<String>();
        var selection = new PreviewSelection(errors::add);
        selection.load(preview, player, true);
        var torch = selection.materials().getFirst();
        selection.focusMaterial(torch.id(), false);
        h.assertTrue(
                selection.visible().size() == 2 && selection.size() == 3, "Focus changed build");
        var first = selection.visible().getFirst();
        var second = selection.visible().getLast();
        selection.omit(first);
        selection.omit(second);
        h.assertTrue(selection.restoring() && selection.need(torch) == 0, "Expected excluded view");
        selection.restoreCell(first);
        h.assertTrue(
                selection.need(torch) == 1 && selection.visible().getFirst() == second,
                "Wrong cell restored");
        var request = new CompoundTag();
        selection.writeFilter(request);
        h.assertTrue(
                Arrays.equals(request.getIntArray("removed"), new int[] {4}), "Wrong dense index");
        var filtered = FilterRequest.read(request).apply(player, original);
        var result = BG2Data.statePosListFromNBTMapArray(filtered);
        h.assertTrue(
                result.get(1).state.is(Blocks.TORCH) && result.get(4).state.isAir(),
                "Server mismatch");
        h.assertTrue(
                BG2Data.statePosListFromNBTMapArray(original).get(4).state.is(Blocks.TORCH),
                "Source mutated");
        h.assertTrue(selection.undo() && !selection.filtered(), "Remaining undo history lost");
        selection.toggle(torch);
        selection.restoreCell(first);
        h.assertTrue(
                selection.size() == 2 && selection.need(torch) == 1, "Restore from disabled type");
        selection.omit(first);
        selection.toggle(selection.materials().getLast());
        h.assertTrue(
                errors.getLast().equals("emptyFilter") && selection.size() == 1,
                "Removed last block");
        selection.restoreAll();
        h.assertTrue(selection.size() == 3 && selection.visible().size() == 3, "Reset failed");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void largeSelection(GameTestHelper h) {
        var player = BlueprintTests.survival(h, "LargeSelection");
        var cells = new ArrayList<StatePos>();
        for (var pos : BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(100, 9, 100))) {
            cells.add(new StatePos(Blocks.STONE.defaultBlockState(), pos.immutable()));
        }
        var preview = new CompoundTag();
        var original = BG2Data.statePosListToNBTMapArray(cells);
        preview.put("data", original);
        var selection = new PreviewSelection(message -> {});
        selection.load(preview, player, true);
        selection.focusMaterial("minecraft:stone", false);
        var first = new BlockPos(50, 4, 50);
        var second = first.east();
        var targets =
                selection.visible().stream()
                        .filter(c -> first.equals(c.pos) || second.equals(c.pos))
                        .toList();
        selection.omit(targets.getFirst());
        selection.omit(targets.getLast());
        selection.focusMaterial("minecraft:stone", true);
        selection.restoreCell(targets.getFirst());
        var request = new CompoundTag();
        selection.writeFilter(request);
        var filtered = FilterRequest.read(request).apply(player, original);
        var result = BG2Data.statePosListFromNBTMapArray(filtered);
        var holes = result.stream().filter(c -> c.state.isAir()).map(c -> c.pos).toList();
        h.assertTrue(
                result.size() == 102010 && holes.equals(List.of(second)),
                "Unexpected holes " + holes);
        h.succeed();
    }
}
