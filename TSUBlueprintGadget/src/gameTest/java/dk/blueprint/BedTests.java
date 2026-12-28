package dk.blueprint;

import com.direwolf20.buildinggadgets2.common.worlddata.BG2Data;
import com.direwolf20.buildinggadgets2.util.GadgetNBT;
import com.direwolf20.buildinggadgets2.util.context.ItemActionContext;
import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BedBlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Set;

@GameTestHolder(Blueprint.ID)
@PrefixGameTestTemplate(false)
public class BedTests {
    @GameTest(template = "empty", batch = "beds", timeoutTicks = 230)
    public static void beds(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var p = BlueprintTests.survival(h, "BedBuilder");
        var hand = InteractionHand.MAIN_HAND;
        var tool = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(Blueprint.ID, Blueprint.ID)));
        p.setItemInHand(hand, tool);
        var origin = h.absolutePos(new BlockPos(2, 60, 2));
        var end = origin.offset(11, 0, 11);
        for (var color : DyeColor.values()) {
            int i = color.getId();
            var bed = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("minecraft:" + color.getName() + "_bed"));
            var facing = Direction.from2DDataValue(i % 4);
            var pos = origin.offset(1 + i % 4 * 3, 0, 1 + i / 4 * 3);
            var foot = bed.defaultBlockState().setValue(BedBlock.FACING, facing)
                    .setValue(BedBlock.PART, BedPart.FOOT).setValue(BedBlock.OCCUPIED, true);
            level.setBlock(pos, foot, 18);
            level.setBlock(pos.relative(facing), foot.setValue(BedBlock.PART, BedPart.HEAD), 18);
        }
        GadgetMode.handle(p, GadgetMode.COPYING.request(null, false));
        GadgetNBT.setCopyStartPos(tool, origin);
        GadgetNBT.setCopyEndPos(tool, end);
        var hit = new BlockHitResult(end.getCenter(), Direction.UP, end, false);
        ((Blueprint.Gadget) tool.getItem()).buildAndStore(new ItemActionContext(end, hit, p, level, hand, tool), tool);
        var world = BG2Data.get(p.server.overworld());
        var cells = world.getCopyPasteList(GadgetNBT.getUUID(GadgetCopy.buffer(tool)), false);
        var code = new ShareCode("Beds", BG2Data.statePosListToNBTMapArray(cells)).encode(level);
        var model = ShareCode.decode(code, level).data();
        var original = AreaMask.working(model);
        var selection = new PreviewSelection(ignored -> {});
        selection.loadCells(original, new CompoundTag(), p, false);
        h.assertTrue(selection.size() == 32 && selection.materials().size() == 16 &&
                selection.materials().stream().allMatch(m -> m.need() == 1), "bed estimate " + selection.materials());
        for (var c : original) {
            if (c.state.isAir()) continue;
            h.assertTrue(!c.state.getValue(BedBlock.OCCUPIED), "occupied bed copied");
            var filtered = MaterialFilter.apply(p, model, Set.of(), new int[]{original.indexOf(c)});
            h.assertTrue(filtered != null && AreaMask.working(filtered).stream()
                    .noneMatch(part -> part.state.is(c.state.getBlock())), "half bed after filtering " + c.pos);
            selection.omit(c);
            h.assertTrue(selection.size() == 30 && selection.materials().stream().mapToInt(selection::need).sum() == 15
                    && selection.undo(), "bed selection");
        }
        var head = original.stream().filter(c -> PairedBlocks.secondary(c.state)).findFirst().orElseThrow();
        var mask = new java.util.BitSet();
        mask.set(AreaMask.of(model).index(head.pos, original.getFirst().pos));
        h.assertTrue(selection.applyArea(mask) && selection.size() == 30
                && selection.materials().stream().mapToInt(selection::need).sum() == 15, "clipped bed preview");
        var masked = AreaMask.working(AreaMask.attach(model, mask));
        h.assertTrue(masked.stream().noneMatch(c -> c.state.is(head.state.getBlock())), "clipped bed in model");
        var clipped = new java.util.ArrayList<StatePos>();
        clipped.add(new StatePos(Blocks.AIR.defaultBlockState(), head.pos));
        PairedBlocks.capture(p, origin, clipped);
        h.assertTrue(clipped.getFirst().state.is(Blocks.VOID_AIR), "partial copy must not excavate");
        var transform = BlueprintTransform.X.then(BlueprintTransform.RIGHT);
        var moved = transform.apply(original);
        var dest = origin.above(12).offset(11, 0, 11);
        var blocked = moved.stream().filter(c -> c.state.is(Blocks.RED_BED) && PairedBlocks.secondary(c.state))
                .findFirst().orElseThrow();
        for (var c : moved) {
            if (c.state.isAir()) continue;
            level.setBlockAndUpdate(dest.offset(c.pos).below(), Blocks.STONE.defaultBlockState());
            if (PairedBlocks.primary(c.state) && !c.state.is(Blocks.BLUE_BED))
                p.getInventory().add(new ItemStack(c.state.getBlock()));
        }
        level.setBlockAndUpdate(dest.offset(blocked.pos), Blocks.GLASS.defaultBlockState());
        GadgetMode.handle(p, GadgetMode.BLUEPRINTS.request(null, false));
        var row = new CompoundTag();
        row.putString("id", "beds");
        new GadgetStorage(tool, world).activate(row, moved);
        var energy = tool.getCapability(Capabilities.EnergyStorage.ITEM);
        energy.receiveEnergy(2000000, false);
        p.setPos(dest.north(2).getCenter());
        GadgetNBT.setAnchorPos(tool, dest.below());
        tool.use(level, p, hand);
        h.runAfterDelay(70, () -> {
            for (var c : moved) {
                var actual = level.getBlockState(dest.offset(c.pos));
                if (c == blocked) h.assertTrue(actual.is(Blocks.GLASS), "overwrote obstruction");
                else if (c.state.is(Blocks.BLUE_BED) || c.state.is(Blocks.RED_BED))
                    h.assertTrue(actual.isAir(), "wrong colour or partial bed");
                else if (!c.state.isAir()) h.assertTrue(actual == c.state, "bed " + c.pos + " " + actual + " expected " + c.state);
            }
            h.assertTrue(p.getInventory().countItem(Blocks.RED_BED.asItem()) == 1, "charged blocked bed");
            level.setBlockAndUpdate(dest.offset(blocked.pos), Blocks.AIR.defaultBlockState());
            p.getInventory().add(new ItemStack(Blocks.BLUE_BED));
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
            GadgetNBT.setAnchorPos(tool, dest.below());
            tool.use(level, p, hand);
        });
        h.runAfterDelay(140, () -> {
            for (var c : original) {
                if (c.state.isAir()) continue;
                var pos = dest.offset(transform.pos(c.pos));
                var facing = c.state.getValue(BedBlock.FACING);
                if (facing.getAxis() == Direction.Axis.X) facing = facing.getOpposite();
                var expected = c.state.setValue(BedBlock.FACING, facing.getClockWise());
                h.assertTrue(level.getBlockState(pos) == expected
                        && level.getBlockEntity(pos) instanceof BedBlockEntity be
                        && be.getColor() == ((BedBlock)c.state.getBlock()).getColor(), "bed colour or direction " + pos);
                h.assertTrue(p.getInventory().countItem(c.state.getBlock().asItem()) == 0, "bed not paid");
            }
            GadgetNBT.toggleSetting(tool, GadgetNBT.ToggleableSettings.PASTE_REPLACE.getName());
            int before = energy.getEnergyStored();
            p.getInventory().add(new ItemStack(Blocks.BLUE_BED));
            GadgetNBT.setAnchorPos(tool, dest.below());
            tool.use(level, p, hand);
            h.runAfterDelay(35, () -> {
                h.assertTrue(before == energy.getEnergyStored() && p.getInventory().countItem(Blocks.BLUE_BED.asItem()) == 1,
                        "repeat bed paste");
                System.out.println("Beds PASSED 16 colours, four directions");
                h.succeed();
            });
        });
    }
}
