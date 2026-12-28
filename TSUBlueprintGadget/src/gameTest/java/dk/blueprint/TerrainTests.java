package dk.blueprint;

import com.direwolf20.buildinggadgets2.util.BuildingUtils;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class TerrainTests {
    @GameTest(template = "empty", batch = "terrain_click")
    public static void independentSelection(GameTestHelper h) {
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "TerrainPicker");
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        player.setItemInHand(hand, tool);
        var a = h.absolutePos(new BlockPos(1, 7, 1));
        var b = a.offset(4, 2, 4);
        GadgetNBT.setCopyStartPos(tool, a.west());
        GadgetNBT.setCopyEndPos(tool, b.east());
        var version = GadgetNBT.setCopyUUID(tool);
        Library.handle(player, GadgetMode.TERRAIN.request(null, false));
        h.assertTrue(GadgetMode.TERRAIN.matches(tool) && !Blueprint.supportsPaste(tool), "terrain tab");
        h.assertTrue(!TerrainMode.stoneOnly(tool), "default soil");
        var choice = new net.minecraft.nbt.CompoundTag();
        choice.putString("op", TerrainFill.OP);
        choice.putBoolean("setStone", true);
        Library.handle(player, choice);
        for (var point : java.util.List.of(a, b)) {
            level.setBlockAndUpdate(point, Blocks.STONE.defaultBlockState());
            player.setXRot(90);
            player.setPos(point.above(3).getBottomCenter());
            player.setOldPosAndRot();
            player.setShiftKeyDown(point.equals(b));
            tool.use(level, player, hand);
        }
        h.assertTrue(TerrainMode.bounds(tool, player).equals(new CopyBounds(a,b)), "wrong terrain corners");
        h.assertTrue(TerrainMode.stoneOnly(tool.copy()), "material lost after selection");
        choice.putBoolean("setStone", false);
        Library.handle(player, choice);
        h.assertTrue(!TerrainMode.stoneOnly(tool), "cannot switch back");
        Library.handle(player, GadgetMode.COPYING.request(null, false));
        h.assertTrue(GadgetMode.COPYING.matches(tool) && GadgetNBT.getCopyStartPos(tool).equals(a.west())
                && GadgetNBT.getCopyEndPos(tool).equals(b.east()) && version.equals(GadgetNBT.getCopyUUID(tool)),
                "copy selection changed");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "terrain")
    public static void backfillSurvival(GameTestHelper h) {
        var level = h.getLevel();
        var player = BlueprintTests.survival(h, "Backfill");
        var pos = h.absolutePos(new BlockPos(2, 7, 2));
        player.setPos(pos.above(3).getBottomCenter());
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("blueprint_gadget:blueprint_gadget")));
        GadgetNBT.setMode(tool, TerrainMode.INSTANCE);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, tool);
        var energy = tool.getCapability(Capabilities.EnergyStorage.ITEM);
        int charged = energy.receiveEnergy(10000, false);
        var cell = new StatePos(Blocks.COBBLESTONE.defaultBlockState(), pos);
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        var energyBefore = energy.getEnergyStored();
        h.assertTrue(!TerrainFill.place(player, tool, cell), "free cobble");
        player.getInventory().setItem(1, new ItemStack(Blocks.COBBLESTONE, 2));
        for (var b : java.util.List.of(Blocks.GLASS, Blocks.WATER, Blocks.SHORT_GRASS, Blocks.CHEST)) {
            level.setBlockAndUpdate(pos, b.defaultBlockState());
            h.assertTrue(!TerrainFill.place(player, tool, cell) && level.getBlockState(pos).is(b), "replaced " + b);
        }
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        java.util.function.Consumer<net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent> deny =
                e -> { if (e.getPos().equals(pos)) e.setCanceled(true); };
        var bus = net.neoforged.neoforge.common.NeoForge.EVENT_BUS;
        bus.addListener(net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent.class, deny);
        try {
            h.assertTrue(!TerrainFill.place(player, tool, cell) && level.getBlockState(pos).isAir(), "claim ignored");
        } finally {
            bus.unregister(deny);
        }
        h.assertTrue(energy.getEnergyStored() == energyBefore, "charged before placement");
        h.assertTrue(TerrainFill.place(player, tool, cell) && level.getBlockState(pos).is(Blocks.COBBLESTONE), "not filled");
        h.assertTrue(!TerrainFill.place(player, tool, cell), "duplicate");
        h.assertTrue(player.getInventory().countItem(Blocks.COBBLESTONE.asItem()) == 1, "wrong cost");
        h.assertTrue(energy.getEnergyStored() == charged - BuildingUtils.getEnergyCost(tool), "wrong energy");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "terrain")
    public static void pitAndCliff(GameTestHelper h) {
        var level = h.getLevel();
        var a = h.absolutePos(new BlockPos(1, 8, 1));
        var b = a.offset(5, 6, 5);
        for (var p : BlockPos.betweenClosed(a.offset(-1,-1,-1), b.offset(1,0,1))) {
            boolean rim = p.getX() < a.getX() || p.getZ() < a.getZ() || p.getX() > b.getX() || p.getZ() > b.getZ();
            level.setBlockAndUpdate(p, (rim || p.getY() < a.getY() ? Blocks.STONE : Blocks.AIR).defaultBlockState());
        }
        var pit = new TerrainPlan(new CopyBounds(b, a));
        pit.collect(level);
        h.assertTrue(pit.cells.size() == 36 * 7, "pit depth " + pit.cells.size());
        for (var c : pit.cells)
            h.assertTrue(c.state.is(c.pos.getY() >= b.getY()-2 ? Blocks.DIRT : Blocks.COBBLESTONE), "soil depth");
        var positions = pit.cells.stream().map(c -> c.pos).toList();
        pit.useCobblestone();
        h.assertTrue(pit.cells.stream().allMatch(c -> c.state.is(Blocks.COBBLESTONE))
                && positions.equals(pit.cells.stream().map(c -> c.pos).toList()), "stone changed slope");
        for (var p : BlockPos.betweenClosed(a.north(), b.offset(1, 0, 1)))
            level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
        var cliff = new TerrainPlan(new CopyBounds(a,b));
        cliff.collect(level);
        int previous = 7;
        for (int x = 0; x < 6; x++) {
            var base = a.offset(x, 0, 2);
            int height = (int)cliff.cells.stream().filter(c -> c.pos.getX() == base.getX() && c.pos.getZ() == base.getZ()).count();
            h.assertTrue(height <= previous && previous - height <= 3, "abrupt cliff " + previous + " -> " + height);
            previous = height;
        }
        h.assertTrue(previous <= 1, "cliff did not taper");
        for (var p : BlockPos.betweenClosed(a.west().above(6), a.west().above(7).south(5)))
            level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
        var roof = new TerrainPlan(new CopyBounds(a,b));
        roof.collect(level);
        h.assertTrue(roof.cells.isEmpty(), "buried ceiling pulled up the cave floor");
        level.setBlockAndUpdate(a, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(a.south(), Blocks.WATER.defaultBlockState());
        var protectedArea = new TerrainPlan(new CopyBounds(a,b));
        protectedArea.collect(level);
        h.assertTrue(protectedArea.cells.stream().noneMatch(c -> c.pos.getX() == a.getX()
                && c.pos.getZ() <= a.getZ()+1), "built over occupied columns");
        h.succeed();
    }
}
