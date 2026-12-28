package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class ChannelTests {
    // Relative Y=0 is the first air cell above the surface. The guide is clicked at -1.
    private static boolean inside(int x, int y, int z) {
        double radius = y == -4 ? 4.5 : y == -3 ? 6.5 : 8.5;
        return x * x + z * z <= radius * radius;
    }

    private static String channel(GameTestHelper h) throws Exception {
        var cells = new ArrayList<StatePos>();
        for (var point : BlockPos.betweenClosed(new BlockPos(-8, -4, -8), new BlockPos(8, 29, 8))) {
            int y = point.getY();
            var block = inside(point.getX(), y, point.getZ())
                    ? (y < 0 ? Blocks.WATER : Blocks.AIR) : Blocks.VOID_AIR;
            cells.add(new StatePos(block.defaultBlockState(), point.immutable()));
        }
        var model = BG2Data.statePosListToNBTMapArray(cells);
        return new ShareCode("Канал 17x4 +30", model).encode(h.getLevel());
    }

    @GameTest(template = "empty", batch = "channel", timeoutTicks = 760)
    public static void dredge(GameTestHelper h) throws Exception {
        exercise(h, BlueprintTests.survival(h, "Dredge"), null, false);
    }

    static void exercise(GameTestHelper h, net.minecraft.server.level.ServerPlayer p,
                         java.util.function.Function<ItemStack, Runnable> network, boolean solid) throws Exception {
        var level = h.getLevel();
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var code = channel(h);
        var library = new Library(p, tool, 2);
        var req = new CompoundTag();
        req.putString("code", code);
        var response = new CompoundTag();
        h.assertTrue(library.apply(p, req, response, "paste"), "BP1 import");
        req.putString("id", response.getString("pending"));
        h.assertTrue(library.apply(p, req, new CompoundTag(), "load"), "activate channel");
        var active = BG2Data.get(p.server.overworld()).getCopyPasteList(GadgetNBT.getUUID(tool), false);
        var selection = new PreviewSelection(ignored -> {});
        selection.loadCells(active, new CompoundTag(), p, false);
        h.assertTrue(selection.size() == 656, "water preview");
        var origin = h.absolutePos(new BlockPos(10, 22, 10));
        var stone = Blocks.STONE.defaultBlockState();
        for (int x = -10; x <= 10; x++) for (int z = -10; z <= 10; z++) {
            var top = origin.offset(x, 0, z);
            for (int y = -5; y <= 0; y++) {
                if (y == 0 && Math.abs(x) <= 5) continue;
                var state = solid || y < -2 || Math.abs(x) > 5 ? stone : Blocks.WATER.defaultBlockState();
                level.setBlock(top.above(y), state, 2);
            }
        }
        level.setBlockAndUpdate(origin.above(29), stone);
        level.setBlockAndUpdate(origin.above(30), stone);
        level.setBlockAndUpdate(origin.below(), Blocks.COBBLESTONE.defaultBlockState());
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(2000000, false);
        if (!GadgetNBT.getPasteReplace(tool))
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
        p.setPos(origin.north(2).above(2).getCenter());
        Runnable check = network == null ? () -> {} : network.apply(tool);
        Runnable paste = () -> {
            if (network == null) {
                var buckets = net.minecraft.world.item.Items.WATER_BUCKET;
                for (int i = 1; i < 36; i++)
                    if (!p.getInventory().getItem(i).is(buckets)) p.getInventory().setItem(i, new ItemStack(buckets));
            }
            if (solid) {
                p.setPos(origin.getCenter());
                p.setXRot(90);
                p.setOldPosAndRot();
                var hit = com.direwolf20.buildinggadgets2.util.VectorHelper.getLookingAt(p, tool);
                h.assertTrue(hit.getBlockPos().equals(origin.below()), "guide hit " + hit);
            } else GadgetNBT.setAnchorPos(tool, origin.below());
            tool.use(level, p, InteractionHand.MAIN_HAND);
        };
        paste.run();
        if (solid) h.runAfterDelay(100, () -> {
            h.assertTrue(level.isEmptyBlock(origin.above(29)), "dry paste should clear overhead");
            h.assertTrue(level.getBlockState(origin.below(3)).is(Blocks.STONE), "dry paste must keep terrain");
            new GadgetStorage(tool, BG2Data.get(p.server.overworld())).setAutoMe(true);
            paste.run();
        });
        if (network == null)
            for (int tick = 50; tick <= 550; tick += 50) h.runAfterDelay(tick, paste::run);
        h.runAfterDelay(690, () -> {
            int wet = 0, sources = 0, volume = 0, failed = 0;
            for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++)
                for (int y = -4; y <= 0; y++) {
                    var pos = origin.offset(x, y, z);
                    var state = level.getBlockState(pos);
                    if (inside(x, y, z)) {
                        if (!state.isAir() && !state.is(Blocks.WATER)) failed++;
                        if (y < 0) {
                            volume++;
                            if (state.is(Blocks.WATER)) wet++;
                            if (state.getFluidState().isSource()) sources++;
                        }
                    } else if (y < -2 || Math.abs(x) > 5)
                        h.assertTrue(state.is(Blocks.STONE), "outside " + pos);
                }
            System.out.println("Channel result " + wet + " wet, " + sources + " sources, " + volume + " cells, " + failed + " blocked");
            h.assertTrue(volume == 656 && sources == volume, "incomplete water column");
            h.assertTrue(failed == 0, "blocked " + failed);
            h.assertTrue(level.getBlockState(origin.below(5)).is(Blocks.STONE), "floor");
            h.assertTrue(level.isEmptyBlock(origin.above(29)) && level.getBlockState(origin.above(30)).is(Blocks.STONE), "height");
            System.out.println("Channel verified " + code);
            check.run();
            h.succeed();
        });
    }
}
