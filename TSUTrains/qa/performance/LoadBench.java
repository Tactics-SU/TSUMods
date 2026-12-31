package dk.trains.wagon.infrastructure;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("tsutrains")
@PrefixGameTestTemplate(false)
public class LoadBench {
    @GameTest(template = "empty")
    public static void loadBench(GameTestHelper h) {
        var store =
                new Goods.Store(
                        BlockPos.ZERO,
                        Trains.HOLD.get().defaultBlockState().setValue(Bin.COUNT, 1));
        var cargo = store.load;
        int n = cargo.getSlots();
        h.assertTrue(n == 4096, "bench config");
        var gem = new ItemStack(Items.DIAMOND, 64);
        long start = System.nanoTime();
        for (int i = 0; i < n; i++) {
            cargo.setStackInSlot(i, gem);
        }
        System.out.println("BENCH fill4096 us " + (System.nanoTime() - start) / 1000);
        for (int run = 0; run < 6; run++) {
            start = System.nanoTime();
            for (int i = 0; i < 1000; i++) {
                var out = cargo.extractItem(i, 1, false);
                if (!cargo.insertItem(i, out, false).isEmpty()) {
                    throw new AssertionError();
                }
            }
            System.out.println("BENCH 1000 pairs us " + (System.nanoTime() - start) / 1000);
        }
        h.assertTrue(cargo.groups() == 32, "full groups");
        h.succeed();
    }
}
