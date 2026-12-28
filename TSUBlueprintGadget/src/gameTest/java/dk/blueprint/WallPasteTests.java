package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class WallPasteTests {
    private static ItemStack prepare(ServerPlayer player, ArrayList<StatePos> cells) {
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        player.setItemInHand(InteractionHand.MAIN_HAND, tool);
        var row = Catalog.get(player.server, GadgetNBT.getUUID(tool)).create("", "Walls", false);
        new GadgetStorage(tool, BG2Data.get(player.server.overworld())).activate(row, cells);
        tool.getCapability(Capabilities.EnergyStorage.ITEM).receiveEnergy(100000, false);
        if (!GadgetNBT.getPasteReplace(tool))
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
        return tool;
    }

    private static void paste(ServerPlayer player, ItemStack tool, BlockPos pos) {
        player.setPos(pos.getCenter().add(0, 0, -2));
        GadgetNBT.setAnchorPos(tool, pos.below());
        tool.use(player.level(), player, InteractionHand.MAIN_HAND);
    }

    @GameTest(template = "empty", batch = "wallRepeat", timeoutTicks = 150)
    public static void repeatWall(GameTestHelper h) {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "WallRepeat");
        var start = h.absolutePos(new BlockPos(2, 8, 2));
        var cells = new ArrayList<StatePos>();
        var blocks = java.util.List.of(Blocks.DIORITE_WALL, Blocks.OAK_FENCE, Blocks.IRON_BARS, Blocks.GLASS_PANE);
        for (int i = 0; i < blocks.size(); i++) {
            var pos = start.east(i);
            level.setBlockAndUpdate(pos.north(), Blocks.STONE.defaultBlockState());
            cells.add(new StatePos(blocks.get(i).defaultBlockState(), BlockPos.ZERO.east(i)));
        }
        var tool = prepare(p, cells);
        for (var block : blocks) p.getInventory().add(new ItemStack(block, 3));
        paste(p, tool, start);
        h.runAfterDelay(50, () -> {
            var energy = tool.getCapability(Capabilities.EnergyStorage.ITEM);
            int before = energy.getEnergyStored();
            var previous = new ArrayList<BlockState>();
            for (int i = 0; i < blocks.size(); i++) {
                var state = level.getBlockState(start.east(i));
                h.assertTrue(state.is(blocks.get(i)) && state != cells.get(i).state, "no connections " + state);
                previous.add(state);
            }
            paste(p, tool, start);
            h.assertTrue(energy.getEnergyStored() == before, "repeat paste spent energy");
            h.runAfterDelay(5, () -> {
                for (int i = 0; i < blocks.size(); i++)
                    h.assertTrue(level.getBlockState(start.east(i)) == previous.get(i), "replaced " + blocks.get(i));
                level.setBlockAndUpdate(start, Blocks.GRANITE_WALL.defaultBlockState());
                paste(p, tool, start);
                h.assertTrue(energy.getEnergyStored() == before - ((Blueprint.Gadget) tool.getItem()).getEnergyCost(),
                        "wrong payment for changed material");
            });
        });
        h.runAfterDelay(115, () -> {
            h.assertTrue(level.getBlockState(start).is(Blocks.DIORITE_WALL), "different wall was skipped");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "wallGap", timeoutTicks = 150)
    public static void wallGap(GameTestHelper h) {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "WallGap");
        var source = h.absolutePos(new BlockPos(3, 8, 1));
        var end = source.south(7);
        var stone = Blocks.STONE.defaultBlockState();
        var wall = Blocks.DIORITE_WALL.defaultBlockState();
        level.setBlockAndUpdate(source.north(), stone);
        for (int i = 0; i <= 7; i++) {
            var pos = source.south(i);
            level.setBlockAndUpdate(pos.below(), stone);
            level.setBlockAndUpdate(pos.east(), i == 7 ? wall : stone);
            level.setBlockAndUpdate(pos.west(), i == 7 ? wall : stone);
        }
        var cells = new ArrayList<StatePos>();
        for (int i = 0; i < 3; i++) {
            level.setBlockAndUpdate(end.west().east(i).above(), stone);
            cells.add(new StatePos(wall, BlockPos.ZERO.east(i)));
        }
        level.setBlockAndUpdate(source, Blocks.WATER.defaultBlockState());
        var tool = prepare(p, cells);
        var energy = tool.getCapability(Capabilities.EnergyStorage.ITEM);
        int before = energy.getEnergyStored();
        p.getInventory().add(new ItemStack(Blocks.DIORITE_WALL));
        h.runAfterDelay(50, () -> {
            h.assertTrue(level.getFluidState(end).getAmount() == 1, "flow did not reach gap");
            paste(p, tool, end.west());
        });
        h.runAfterDelay(110, () -> {
            var state = level.getBlockState(end);
            h.assertTrue(state.is(Blocks.DIORITE_WALL) && state.getValue(WallBlock.WEST_WALL) == WallSide.TALL
                    && state.getValue(WallBlock.EAST_WALL) == WallSide.TALL, "gap under roof " + state);
            paste(p, tool, end.west());
            h.assertTrue(energy.getEnergyStored() == before - ((Blueprint.Gadget) tool.getItem()).getEnergyCost(),
                    "expected one charge");
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "wallWater", timeoutTicks = 120)
    public static void wallInWater(GameTestHelper h) {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "WallWater");
        var start = h.absolutePos(new BlockPos(1, 8, 2));
        var cells = new ArrayList<StatePos>();
        for (int i = 0; i <= 8; i++) {
            var pos = start.east(i);
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, i));
            cells.add(new StatePos(Blocks.DIORITE_WALL.defaultBlockState(), BlockPos.ZERO.east(i)));
        }
        var tool = prepare(p, cells);
        p.getInventory().add(new ItemStack(Blocks.DIORITE_WALL, 9));
        h.assertTrue(level.getFluidState(start.east(7)).getAmount() == 1, "not the last flowing block");
        paste(p, tool, start);
        h.runAfterDelay(75, () -> {
            h.assertTrue(level.getBlockState(start.east(7)).is(Blocks.DIORITE_WALL), "last flowing water skipped");
            for (int i = 0; i <= 8; i++)
                h.assertTrue(level.getBlockState(start.east(i)).is(Blocks.DIORITE_WALL), "water level " + i);
            h.assertTrue(p.getInventory().countItem(Blocks.DIORITE_WALL.asItem()) == 0, "wall payment");
            h.succeed();
        });
    }
}
