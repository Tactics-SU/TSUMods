package dk.blueprint;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class BoundsTests {
    @GameTest(template = "empty")
    public static void bounds(GameTestHelper h) {
        var a = new BlockPos(-7, 11, 18);
        var b = new BlockPos(2, 8, 24);
        for (var box : new CopyBounds[]{new CopyBounds(a, b), new CopyBounds(b, a), new CopyBounds(a, a)}) {
            for (var d : Direction.values()) {
                var out = box.move(box, d, 1);
                var axis = d.getAxis();
                h.assertTrue(out.size(axis) == box.size(axis) + 1, "expand " + d);
                h.assertTrue(Math.min(out.start().get(axis), out.end().get(axis))
                        == Math.min(box.start().get(axis), box.end().get(axis)) + Math.min(0, d.getAxisDirection().getStep()),
                        "wrong face " + d);
                h.assertTrue(out.move(box, d, -1).equals(box), "reverse " + d);
                var shrunk = box;
                for (int i = 1; i < box.size(axis); i++) shrunk = shrunk.move(box, d, -1);
                h.assertTrue(shrunk.move(box, d, -1).equals(shrunk), "crossed corners");
                for (int i = 1; i < box.size(axis); i++) shrunk = shrunk.move(box, d, 1);
                h.assertTrue(shrunk.equals(box), "corner order");
            }
        }
        h.assertTrue(CopyBounds.forward(47, Direction.SOUTH) == Direction.SOUTH
                && CopyBounds.forward(50, Direction.SOUTH) == Direction.WEST
                && CopyBounds.forward(-90, Direction.SOUTH) == Direction.EAST
                && CopyBounds.forward(180, Direction.SOUTH) == Direction.NORTH, "rotation");
        var max = new CopyBounds(BlockPos.ZERO, new BlockPos(99, 9, 99));
        h.assertTrue(max.fits() && !max.move(max, Direction.UP, 1).fits()
                && !new CopyBounds(BlockPos.ZERO, new BlockPos(501, 0, 0)).fits(), "BG2 limits");
        h.succeed();
    }
}
