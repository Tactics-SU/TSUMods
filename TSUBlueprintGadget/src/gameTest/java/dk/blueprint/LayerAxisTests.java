package dk.blueprint;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class LayerAxisTests {
    @GameTest(template = "empty", batch = "grid")
    public static void fractionalZoom(GameTestHelper h) {
        for (int size : new int[]{1, 7, 100, 256}) {
            for (float step : new float[]{1, 2.37f, 6, 8.95f, 18, 31.104f, 48}) {
                for (float shift : new float[]{-10000, -13.1f, 0, 10000}) {
                    float pan = LayerAxis.clampPan(shift, size, step);
                    var axis = LayerAxis.project(19, 278, size, step, pan);
                    h.assertTrue(axis.first() >= 0 && axis.last() < size && axis.first() <= axis.last(),
                            "invalid visible range");
                    h.assertTrue(axis.cellAt(axis.start() - 1) == -1 && axis.cellAt(axis.end()) == -1,
                            "cursor outside grid");
                    for (int i = axis.first(); i <= axis.last(); i++) {
                        h.assertTrue(axis.cellAt(axis.edge(i)) == i, "left edge mismatch");
                        h.assertTrue(axis.cellAt(axis.edge(i + 1) - 1) == i, "right edge mismatch");
                    }
                }
            }
        }
        h.succeed();
    }
}
