package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.setup.Registration;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.direwolf20.buildinggadgets2.util.modes.Copy;
import com.direwolf20.buildinggadgets2.util.modes.Paste;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class AxisTests {
    @GameTest(template = "empty", batch = "axesLibrary", timeoutTicks = 140)
    public static void lockedBlueprint(GameTestHelper h) throws Exception {
        check(h, true);
    }

    @GameTest(template = "empty", batch = "axesVanilla", timeoutTicks = 140)
    public static void lockedCopyPaste(GameTestHelper h) throws Exception {
        check(h, false);
    }

    private static void check(GameTestHelper h, boolean library) throws Exception {
        var p = BlueprintTests.survival(h, "Axes");
        var level = h.getLevel();
        var tool = new ItemStack(library ? BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget"))
                : Registration.CopyPaste_Gadget.get());
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        GadgetNBT.setMode(tool, new Paste());
        var id = GadgetNBT.getUUID(tool);
        var cells = new ArrayList<>(List.of(new StatePos(Blocks.GOLD_BLOCK.defaultBlockState(), BlockPos.ZERO)));
        var hit = h.absolutePos(new BlockPos(4, 10, 4));
        var lock = hit.offset(-2, 3, -1);
        for (int mask = 0; mask <= 7; mask++) {
            Library.handle(p, new AxisLocks(mask, lock).request(tool));
            var restored = ItemStack.parse(level.registryAccess(), tool.save(level.registryAccess())).orElseThrow();
            var pos = AxisLocks.read(restored).apply(hit);
            h.assertTrue(pos.equals(new BlockPos((mask & 1) == 0 ? hit.getX() : lock.getX(),
                    (mask & 2) == 0 ? hit.getY() : lock.getY(), (mask & 4) == 0 ? hit.getZ() : lock.getZ())), "mask " + mask);
        }
        var shift = new BlockPos(-64, 1, 64);
        Library.handle(p, new AxisLocks(3, lock).request(tool, shift));
        h.assertTrue(GadgetNBT.getRelativePaste(tool).equals(shift), "combined offset");
        Library.handle(p, AxisLocks.FREE.request(tool, shift.east(129)));
        Library.handle(p, new AxisLocks(2, hit.above(4096)).request(tool, BlockPos.ZERO));
        h.assertTrue(GadgetNBT.getRelativePaste(tool).equals(shift) && AxisLocks.read(tool).mask() == 3,
                "partial position update");
        Library.handle(p, new AxisLocks(8, hit).request(tool));
        Library.handle(p, new AxisLocks(2, hit.above(4096)).request(tool));
        h.assertTrue(AxisLocks.read(tool).mask() == 3, "invalid axes accepted");
        GadgetNBT.setMode(tool, new Copy());
        h.assertTrue(AxisLocks.read(tool).mask() == 0, "selection locked");
        GadgetNBT.setMode(tool, new Paste());
        if (library) {
            var c = Catalog.get(p.server, id);
            var row = c.create("", "Axis", false);
            c.store(row, BG2Data.statePosListToNBTMapArray(cells));
            c.rows.put(row.getString("id"), row);
            var req = new CompoundTag();
            req.putString("id", row.getString("id"));
            h.assertTrue(new Library(p, tool, 2).apply(p, req, new CompoundTag(), "select"), "activate");
        } else {
            BG2Data.get(p.server.overworld()).addToCopyPaste(id, cells);
            GadgetNBT.setCopyUUID(tool);
        }
        h.assertTrue(AxisLocks.read(tool).mask() == 3, "lost locks");
        var other = tool.copy();
        GadgetNBT.setUUID(other);
        Library.handle(p, AxisLocks.FREE.request(other));
        h.assertTrue(AxisLocks.read(tool).mask() == 3, "wrong gadget");
        Library.handle(p, new AxisLocks(3, lock).request(tool, new BlockPos(1, 1, 2)));
        if (GadgetNBT.getPasteReplace(tool))
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
        var power = tool.getCapability(Capabilities.EnergyStorage.ITEM);
        power.receiveEnergy(2000000, false);
        int start = power.getEnergyStored();
        p.getInventory().setItem(1, new ItemStack(Items.GOLD_BLOCK, 2));
        var first = hit.offset(-2, 3, 2);
        var next = first.south(2);
        level.setBlockAndUpdate(hit, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(next, Blocks.STONE.defaultBlockState());
        p.setPos(hit.above().getBottomCenter());
        p.setXRot(90);
        p.setOldPosAndRot();
        Library.handle(p, new AxisLocks(1, hit.east(5000)).request(tool));
        tool.use(level, p, InteractionHand.MAIN_HAND);
        h.assertTrue(power.getEnergyStored() == start, "unreachable placement");
        Library.handle(p, new AxisLocks(3, lock).request(tool));
        h.assertTrue(AxisLocks.origin(tool, hit).equals(first), "offset");
        tool.use(level, p, InteractionHand.MAIN_HAND);
        h.runAfterDelay(40, () -> {
            h.assertTrue(level.getBlockState(first).is(Blocks.GOLD_BLOCK), "build");
            h.assertTrue(p.getInventory().countItem(Items.GOLD_BLOCK) == 1 && power.getEnergyStored() < start, "cost");
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
            GadgetNBT.setAnchorPos(tool, hit.offset(1, 1, 2));
            tool.use(level, p, InteractionHand.MAIN_HAND);
        });
        h.runAfterDelay(90, () -> {
            h.assertTrue(level.getBlockState(next).is(Blocks.GOLD_BLOCK), "replace");
            h.assertTrue(p.getInventory().countItem(Items.GOLD_BLOCK) == 0, "exchange cost");
            Library.handle(p, AxisLocks.FREE.request(tool));
            h.assertTrue(AxisLocks.origin(tool, hit).equals(hit.offset(1, 2, 2)), "reset");
            h.succeed();
        });
    }
}
