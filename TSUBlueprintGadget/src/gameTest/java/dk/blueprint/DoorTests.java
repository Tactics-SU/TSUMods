package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.GadgetUtils;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class DoorTests {
    @GameTest(template = "empty", batch = "pairedDoors", timeoutTicks = 180)
    public static void pairedDoors(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "DoorBuilder");
        var hand = InteractionHand.MAIN_HAND;
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        p.setItemInHand(hand, tool);
        var origin = h.absolutePos(new BlockPos(4, 48, 4));
        var end = origin.east(2).above();
        var dest = origin.south(5);
        var block = Rails.enabled() ? BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:train_door")) : Blocks.IRON_DOOR;
        h.assertTrue(block instanceof DoorBlock && !GadgetUtils.isValidBlockState(block.defaultBlockState(), level, origin),
                "BG2 door deny " + block);
        for (int i = 0; i < 3; i++) {
            var state = (i == 0 ? Blocks.OAK_DOOR : block).defaultBlockState()
                    .setValue(DoorBlock.FACING, Direction.WEST)
                    .setValue(DoorBlock.HINGE, i == 2 ? DoorHingeSide.RIGHT : DoorHingeSide.LEFT)
                    .setValue(DoorBlock.OPEN, i != 1);
            var pos = origin.east(i);
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(dest.east(i).below(), Blocks.STONE.defaultBlockState());
            level.setBlock(pos, state, 18);
            level.setBlock(pos.above(), state.cycle(DoorBlock.HALF), 18);
        }
        GadgetMode.handle(p, GadgetMode.COPYING.request(null, false));
        GadgetNBT.setCopyStartPos(tool, origin);
        GadgetNBT.setCopyEndPos(tool, end);
        var hit = new BlockHitResult(end.getCenter(), Direction.UP, end, false);
        ((Blueprint.Gadget) tool.getItem()).buildAndStore(new ItemActionContext(end, hit, p, level, hand, tool), tool);
        var world = BG2Data.get(p.server.overworld());
        var cells = world.getCopyPasteList(GadgetNBT.getUUID(GadgetCopy.buffer(tool)), false);
        h.assertTrue(cells.size() == 6 && cells.stream().allMatch(c -> PairedBlocks.supported(c.state)), "door capture " + cells);
        var data = ShareCode.decode(new ShareCode("Doors", BG2Data.statePosListToNBTMapArray(cells)).encode(level), level).data();
        var selection = new PreviewSelection(ignored -> {});
        selection.loadCells(AreaMask.working(data), new CompoundTag(), p, false);
        h.assertTrue(selection.materials().stream().mapToInt(m -> m.need()).sum() == 3, "door estimate " + selection.materials());
        var upper = cells.stream().filter(c -> PairedBlocks.secondary(c.state)).findFirst().orElseThrow();
        var filtered = MaterialFilter.apply(p, data, java.util.Set.of(), new int[]{cells.indexOf(upper)});
        h.assertTrue(filtered != null && AreaMask.working(filtered).stream()
                .filter(c -> PairedBlocks.supported(c.state)).count() == 4, "incomplete door after filter");
        var mask = new java.util.BitSet();
        mask.set(AreaMask.of(data).index(upper.pos, cells.getFirst().pos));
        h.assertTrue(selection.applyArea(mask) && selection.size() == 4
                && selection.materials().stream().mapToInt(selection::need).sum() == 2, "door area");
        var mirror = BlueprintTransform.X.apply(AreaMask.working(data));
        h.assertTrue(mirror.stream().allMatch(c -> c.state.getValue(DoorBlock.FACING) == Direction.EAST), "mirror");
        GadgetMode.handle(p, GadgetMode.BLUEPRINTS.request(null, false));
        var row = new CompoundTag();
        row.putString("id", "doors");
        new GadgetStorage(tool, world).activate(row, AreaMask.working(data));
        var energy = tool.getCapability(Capabilities.EnergyStorage.ITEM);
        energy.receiveEnergy(2000000, false);
        p.getInventory().add(new ItemStack(Blocks.OAK_DOOR));
        p.getInventory().add(new ItemStack(block, 2));
        p.setPos(dest.north(2).getCenter());
        level.setBlockAndUpdate(dest.above(), Blocks.GLASS.defaultBlockState());
        GadgetNBT.setAnchorPos(tool, dest.below());
        tool.use(level, p, hand);
        h.runAfterDelay(50, () -> {
            h.assertTrue(level.isEmptyBlock(dest) && level.getBlockState(dest.above()).is(Blocks.GLASS)
                    && p.getInventory().countItem(Blocks.OAK_DOOR.asItem()) == 1, "blocked door");
            h.assertTrue(p.getInventory().countItem(block.asItem()) == 0, "door bill " + level.getBlockState(dest.east()));
            level.setBlockAndUpdate(dest.above(), Blocks.AIR.defaultBlockState());
            GadgetNBT.setAnchorPos(tool, dest.below());
            tool.use(level, p, hand);
        });
        h.runAfterDelay(100, () -> {
            for (var c : cells) {
                var actual = level.getBlockState(dest.offset(c.pos));
                h.assertTrue(actual == c.state, "door " + c.pos + " expected " + c.state + " got " + actual);
            }
            h.assertTrue(p.getInventory().countItem(Blocks.OAK_DOOR.asItem()) == 0, "oak bill");
            int before = energy.getEnergyStored();
            p.getInventory().add(new ItemStack(block));
            GadgetNBT.setAnchorPos(tool, dest.below());
            tool.use(level, p, hand);
            h.runAfterDelay(30, () -> {
                h.assertTrue(energy.getEnergyStored() == before && p.getInventory().countItem(block.asItem()) == 1,
                        "repeat door paste");
                System.out.println("Paired doors PASSED " + block);
                h.succeed();
            });
        });
    }
}
